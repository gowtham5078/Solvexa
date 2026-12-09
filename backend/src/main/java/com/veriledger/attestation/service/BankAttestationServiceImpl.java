package com.veriledger.attestation.service;

import com.veriledger.attestation.crypto.KeyCustodyService;
import com.veriledger.attestation.dto.BankAttestationResponse;
import com.veriledger.attestation.dto.BankTrustedKeyResponse;
import com.veriledger.attestation.dto.RegisterBankKeyRequest;
import com.veriledger.attestation.dto.RotateBankKeyRequest;
import com.veriledger.attestation.dto.SubmitBankAttestationRequest;
import com.veriledger.attestation.entity.AttestationStatus;
import com.veriledger.attestation.entity.BankAttestation;
import com.veriledger.attestation.entity.BankKeyStatus;
import com.veriledger.attestation.entity.BankTrustedKey;
import com.veriledger.attestation.repository.BankAttestationRepository;
import com.veriledger.attestation.repository.BankTrustedKeyRepository;
import com.veriledger.audit.service.AuditService;
import com.veriledger.common.exception.BusinessException;
import com.veriledger.common.exception.ResourceNotFoundException;
import com.veriledger.events.model.KafkaTopics;
import com.veriledger.events.outbox.OutboxService;
import com.veriledger.redis.DashboardCacheInvalidator;
import com.veriledger.snapshot.entity.FinancialSnapshot;
import com.veriledger.snapshot.entity.SnapshotReviewStatus;
import com.veriledger.snapshot.entity.SnapshotStatus;
import com.veriledger.snapshot.repository.FinancialSnapshotRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

@Service
public class BankAttestationServiceImpl implements BankAttestationService {

    private static final Logger log = LoggerFactory.getLogger(BankAttestationServiceImpl.class);
    private static final Duration MAX_CLOCK_SKEW = Duration.ofSeconds(60);

    private final BankTrustedKeyRepository keyRepository;
    private final BankAttestationRepository attestationRepository;
    private final FinancialSnapshotRepository snapshotRepository;
    private final AuditService auditService;
    private final OutboxService outboxService;
    private final TransactionTemplate requiresNewTx;

    @Autowired(required = false)
    private DashboardCacheInvalidator cacheInvalidator;

    @Autowired(required = false)
    private KeyCustodyService keyCustodyService;

    public BankAttestationServiceImpl(
            BankTrustedKeyRepository keyRepository,
            BankAttestationRepository attestationRepository,
            FinancialSnapshotRepository snapshotRepository,
            AuditService auditService,
            OutboxService outboxService,
            PlatformTransactionManager transactionManager) {
        this.keyRepository = keyRepository;
        this.attestationRepository = attestationRepository;
        this.snapshotRepository = snapshotRepository;
        this.auditService = auditService;
        this.outboxService = outboxService;
        this.requiresNewTx = new TransactionTemplate(transactionManager);
        this.requiresNewTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @Override
    @Transactional
    public BankTrustedKeyResponse registerTrustedKey(UUID actorUserId, RegisterBankKeyRequest request) {
        String keyId = request.keyId().trim();
        if (keyRepository.existsByKeyId(keyId)) {
            throw new BusinessException("Bank trusted key already exists: " + keyId, HttpStatus.CONFLICT);
        }
        if (!request.validUntil().isAfter(request.validFrom())) {
            throw new BusinessException("Key validUntil must be after validFrom", HttpStatus.BAD_REQUEST);
        }

        // Validate SPKI Ed25519 key format upfront
        try {
            if (keyCustodyService != null) {
                keyCustodyService.validatePublicKeyFormat(request.publicKeyBase64());
            } else {
                Ed25519AttestationCrypto.decodeSpkiPublicKey(request.publicKeyBase64());
            }
        } catch (IllegalArgumentException ex) {
            throw new BusinessException("Invalid Ed25519 SPKI public key: " + ex.getMessage(), HttpStatus.BAD_REQUEST);
        }

        BankTrustedKey saved = keyRepository.save(new BankTrustedKey(
                UUID.randomUUID(),
                request.institution().trim(),
                keyId,
                request.publicKeyBase64().trim(),
                request.validFrom(),
                request.validUntil(),
                actorUserId
        ));

        auditService.recordEvent(
                actorUserId,
                "BANK_KEY_REGISTERED",
                "BANK_TRUSTED_KEY",
                saved.getId(),
                keyId,
                Map.of(
                        "institution", saved.getInstitution(),
                        "keyId", keyId,
                        "validFrom", saved.getValidFrom().toString(),
                        "validUntil", saved.getValidUntil().toString()
                )
        );

        return BankTrustedKeyResponse.from(saved);
    }

    @Override
    @Transactional
    public BankTrustedKeyResponse rotateTrustedKey(
            UUID actorUserId,
            String existingKeyId,
            RotateBankKeyRequest request) {
        BankTrustedKey currentKey = keyRepository.findByKeyId(existingKeyId.trim())
                .orElseThrow(() -> new ResourceNotFoundException("Trusted bank key not found: " + existingKeyId));
        BankKeyStatus effective = currentKey.effectiveStatusAt(Instant.now());
        if (effective == BankKeyStatus.REVOKED || effective == BankKeyStatus.COMPROMISED) {
            throw new BusinessException("Cannot rotate a revoked or compromised key via routine rotation",
                    HttpStatus.CONFLICT);
        }
        String newKeyId = request.newKeyId().trim();
        if (keyRepository.existsByKeyId(newKeyId)) {
            throw new BusinessException("Replacement key ID already exists: " + newKeyId, HttpStatus.CONFLICT);
        }
        if (!request.validUntil().isAfter(request.validFrom())) {
            throw new BusinessException("Replacement key validUntil must be after validFrom", HttpStatus.BAD_REQUEST);
        }
        try {
            Ed25519AttestationCrypto.decodeSpkiPublicKey(request.publicKeyBase64());
        } catch (IllegalArgumentException ex) {
            throw new BusinessException("Invalid Ed25519 SPKI public key: " + ex.getMessage(), HttpStatus.BAD_REQUEST);
        }

        BankTrustedKey replacement = keyRepository.save(new BankTrustedKey(
                UUID.randomUUID(),
                currentKey.getInstitution(),
                newKeyId,
                request.publicKeyBase64().trim(),
                request.validFrom(),
                request.validUntil(),
                actorUserId
        ));

        String reason = (request.reason() == null || request.reason().isBlank())
                ? "Routine key rotation to " + newKeyId
                : request.reason().trim();
        currentKey.markSuperseded(newKeyId, reason);
        keyRepository.save(currentKey);

        auditService.recordEvent(
                actorUserId,
                "BANK_KEY_ROTATED",
                "BANK_TRUSTED_KEY",
                replacement.getId(),
                newKeyId,
                Map.of(
                        "previousKeyId", currentKey.getKeyId(),
                        "newKeyId", newKeyId,
                        "institution", currentKey.getInstitution(),
                        "reason", reason
                )
        );
        return BankTrustedKeyResponse.from(replacement);
    }

    @Override
    @Transactional
    public BankTrustedKeyResponse revokeTrustedKey(UUID actorUserId, String keyId, String reason) {
        BankTrustedKey key = keyRepository.findByKeyId(keyId.trim())
                .orElseThrow(() -> new ResourceNotFoundException("Trusted bank key not found: " + keyId));
        if (key.isRevoked()) {
            throw new BusinessException("Trusted bank key is already revoked", HttpStatus.CONFLICT);
        }
        String cleanReason = (reason == null || reason.isBlank()) ? "Key revoked by administrator" : reason.trim();
        key.revoke(cleanReason);
        keyRepository.save(key);

        List<BankAttestation> activeAttestations =
                attestationRepository.findAllByKeyIdAndStatus(key.getKeyId(), AttestationStatus.ACCEPTED);
        for (BankAttestation attestation : activeAttestations) {
            attestation.revoke("Signing key revoked: " + cleanReason);
        }
        if (!activeAttestations.isEmpty()) {
            attestationRepository.saveAll(activeAttestations);
        }

        auditService.recordEvent(
                actorUserId,
                "BANK_KEY_REVOKED",
                "BANK_TRUSTED_KEY",
                key.getId(),
                key.getKeyId(),
                Map.of(
                        "keyId", key.getKeyId(),
                        "reason", cleanReason,
                        "revokedAttestations", activeAttestations.size()
                )
        );
        return BankTrustedKeyResponse.from(key);
    }

    @Override
    @Transactional
    public BankTrustedKeyResponse markKeyCompromised(UUID actorUserId, String keyId, String reason) {
        BankTrustedKey key = keyRepository.findByKeyId(keyId.trim())
                .orElseThrow(() -> new ResourceNotFoundException("Trusted bank key not found: " + keyId));
        if (key.getStatus() == BankKeyStatus.COMPROMISED) {
            throw new BusinessException("Trusted bank key is already marked COMPROMISED", HttpStatus.CONFLICT);
        }
        String cleanReason = (reason == null || reason.isBlank()) ? "Key compromise reported" : reason.trim();
        key.markCompromised(cleanReason);
        keyRepository.save(key);

        List<BankAttestation> activeAttestations =
                attestationRepository.findAllByKeyIdAndStatus(key.getKeyId(), AttestationStatus.ACCEPTED);
        for (BankAttestation attestation : activeAttestations) {
            attestation.revoke("Signing key compromised: " + cleanReason);
        }
        if (!activeAttestations.isEmpty()) {
            attestationRepository.saveAll(activeAttestations);
        }

        auditService.recordEvent(
                actorUserId,
                "BANK_KEY_COMPROMISED",
                "BANK_TRUSTED_KEY",
                key.getId(),
                key.getKeyId(),
                Map.of(
                        "keyId", key.getKeyId(),
                        "reason", cleanReason,
                        "revokedAttestations", activeAttestations.size()
                )
        );
        return BankTrustedKeyResponse.from(key);
    }

    @Override
    @Transactional(readOnly = true)
    public List<BankTrustedKeyResponse> listTrustedKeys() {
        return keyRepository.findAllByOrderByCreatedAtDesc().stream()
                .map(BankTrustedKeyResponse::from)
                .toList();
    }

    @Override
    @Transactional
    public BankAttestationResponse submitAndVerifyAttestation(
            UUID actorUserId,
            SubmitBankAttestationRequest request) {
        String institution = request.institution().trim();
        String currency = request.currency().trim().toUpperCase(Locale.ROOT);
        String accountScope = (request.accountScope() == null || request.accountScope().isBlank())
                ? "POOLED_CUSTOMER_TRUST_" + currency
                : request.accountScope().trim();
        String keyId = request.keyId().trim();

        String canonicalPayload = Ed25519AttestationCrypto.canonicalPayload(
                institution,
                request.snapshotId(),
                request.assetAmountMinor(),
                currency,
                request.available(),
                accountScope,
                request.issuedAt(),
                request.expiresAt(),
                keyId
        );
        String digest = Ed25519AttestationCrypto.sha256Hex(canonicalPayload);

        FinancialSnapshot snapshot = snapshotRepository.findById(request.snapshotId())
                .orElseThrow(() -> new ResourceNotFoundException("Snapshot not found"));

        String failureReason = validateAttestationRules(
                snapshot, institution, currency, accountScope, keyId,
                request, canonicalPayload, digest
        );
        if (failureReason != null) {
            persistRejectedAttestation(
                    actorUserId, institution, snapshot.getId(), request, currency, accountScope,
                    keyId, digest, failureReason
            );
            throw new BusinessException("Bank attestation rejected: " + failureReason, HttpStatus.UNPROCESSABLE_ENTITY);
        }

        // Supersede any previous ACCEPTED attestation for this snapshot (new valid attestation replaces old)
        attestationRepository.findFirstBySnapshotIdAndStatusOrderByVerifiedAtDesc(
                        snapshot.getId(), AttestationStatus.ACCEPTED)
                .ifPresent(existing -> {
                    existing.supersede();
                    attestationRepository.save(existing);
                });

        keyRepository.findByKeyId(keyId).ifPresent(k -> {
            k.recordUsage(Instant.now());
            keyRepository.save(k);
        });

        BankAttestation accepted = attestationRepository.save(new BankAttestation(
                UUID.randomUUID(),
                institution,
                snapshot.getId(),
                request.assetAmountMinor(),
                currency,
                request.available(),
                accountScope,
                request.issuedAt(),
                request.expiresAt(),
                keyId,
                digest,
                request.signature().trim(),
                AttestationStatus.ACCEPTED,
                null,
                actorUserId
        ));

        Map<String, Object> meta = Map.of(
                "attestationId", accepted.getId().toString(),
                "snapshotId", snapshot.getId().toString(),
                "institution", institution,
                "assetAmountMinor", request.assetAmountMinor(),
                "currency", currency,
                "keyId", keyId,
                "attestationDigest", digest
        );
        auditService.recordEvent(
                actorUserId,
                "BANK_ATTESTATION_ACCEPTED",
                "BANK_ATTESTATION",
                accepted.getId(),
                snapshot.getId().toString(),
                meta
        );
        outboxService.enqueue(
                "BANK_ATTESTATION",
                accepted.getId(),
                "BANK_ATTESTATION_ACCEPTED",
                KafkaTopics.ATTESTATION_EVENTS,
                snapshot.getId().toString(),
                null,
                request.assetAmountMinor(),
                currency,
                meta
        );

        log.info("Accepted Ed25519 bank attestation id={} snapshot={} amountMinor={} currency={}",
                accepted.getId(), snapshot.getId(), request.assetAmountMinor(), currency);

        if (cacheInvalidator != null) {
            cacheInvalidator.evictAdminDashboardAfterCommit();
        }
        return BankAttestationResponse.from(accepted);
    }

    @Override
    @Transactional
    public BankAttestationResponse revokeAttestation(UUID actorUserId, UUID attestationId, String reason) {
        BankAttestation attestation = attestationRepository.findById(attestationId)
                .orElseThrow(() -> new ResourceNotFoundException("Bank attestation not found"));
        if (attestation.getStatus() == AttestationStatus.REVOKED) {
            throw new BusinessException("Bank attestation is already revoked", HttpStatus.CONFLICT);
        }

        String cleanReason = (reason == null || reason.isBlank()) ? "Attestation revoked" : reason.trim();
        attestation.revoke(cleanReason);
        attestationRepository.save(attestation);

        Map<String, Object> meta = Map.of(
                "attestationId", attestationId.toString(),
                "snapshotId", attestation.getSnapshotId().toString(),
                "reason", cleanReason
        );
        auditService.recordEvent(
                actorUserId,
                "BANK_ATTESTATION_REVOKED",
                "BANK_ATTESTATION",
                attestationId,
                attestation.getSnapshotId().toString(),
                meta
        );
        outboxService.enqueue(
                "BANK_ATTESTATION",
                attestationId,
                "BANK_ATTESTATION_REVOKED",
                KafkaTopics.ATTESTATION_EVENTS,
                attestation.getSnapshotId().toString(),
                null,
                attestation.getAssetAmountMinor(),
                attestation.getCurrency(),
                meta
        );
        if (cacheInvalidator != null) {
            cacheInvalidator.evictAdminDashboardAfterCommit();
        }
        return BankAttestationResponse.from(attestation);
    }

    @Override
    @Transactional(readOnly = true)
    public List<BankAttestationResponse> listSnapshotAttestations(UUID snapshotId) {
        return attestationRepository.findAllBySnapshotIdOrderByVerifiedAtDesc(snapshotId).stream()
                .map(BankAttestationResponse::from)
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public BankAttestationResponse getActiveAttestationForSnapshot(UUID snapshotId) {
        BankAttestation active = attestationRepository
                .findFirstBySnapshotIdAndStatusOrderByVerifiedAtDesc(snapshotId, AttestationStatus.ACCEPTED)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "No active accepted bank attestation found for snapshot " + snapshotId
                ));
        if (!active.getExpiresAt().isAfter(Instant.now())) {
            throw new BusinessException("Bank attestation has expired", HttpStatus.UNPROCESSABLE_ENTITY);
        }
        return BankAttestationResponse.from(active);
    }

    private String validateAttestationRules(
            FinancialSnapshot snapshot,
            String institution,
            String currency,
            String accountScope,
            String keyId,
            SubmitBankAttestationRequest request,
            String canonicalPayload,
            String digest) {
        // 3. Snapshot binding & eligibility
        if (snapshot.getStatus() != SnapshotStatus.COMPLETED || !snapshot.isReconciliationPassed()) {
            return "Target snapshot is not reconciled COMPLETED";
        }
        if (snapshot.getReviewStatus() != SnapshotReviewStatus.APPROVED
                && snapshot.getReviewStatus() != SnapshotReviewStatus.ELIGIBLE_FOR_PROOF) {
            return "Target snapshot must be APPROVED or ELIGIBLE_FOR_PROOF (current: " + snapshot.getReviewStatus() + ")";
        }

        // 4. Currency consistency
        if (!snapshot.getCurrency().equals(currency)) {
            return "Currency mismatch: snapshot is " + snapshot.getCurrency() + " but attestation is " + currency;
        }

        // 8. Account and asset scope
        String expectedScope = "POOLED_CUSTOMER_TRUST_" + currency;
        if (!expectedScope.equals(accountScope)) {
            return "Invalid accountScope: expected " + expectedScope + " but received " + accountScope;
        }

        // 6. Availability & unencumbered check
        if (!Boolean.TRUE.equals(request.available())) {
            return "Bank assets are marked unavailable or encumbered";
        }

        // 5. Freshness and expiry
        Instant now = Instant.now();
        if (!request.expiresAt().isAfter(request.issuedAt())) {
            return "expiresAt must be after issuedAt";
        }
        if (!request.expiresAt().isAfter(now)) {
            return "Bank attestation has expired";
        }
        if (request.issuedAt().isAfter(now.plus(MAX_CLOCK_SKEW))) {
            return "Bank attestation issuedAt is too far in the future";
        }
        if (request.issuedAt().isBefore(snapshot.getCutoffTime().minus(Duration.ofHours(24)))) {
            return "Bank attestation is stale relative to snapshot cutoff time";
        }

        // 7. Prevent replay of previously revoked attestation
        if (attestationRepository.existsByAttestationDigestAndStatus(digest, AttestationStatus.REVOKED)) {
            return "This bank attestation was revoked and cannot be reused";
        }

        // 2. Trusted public key lookup & validity
        BankTrustedKey trustedKey = keyRepository.findByKeyId(keyId).orElse(null);
        if (trustedKey == null) {
            return "Untrusted bank keyId: " + keyId;
        }
        if (!trustedKey.getInstitution().equals(institution)) {
            return "Institution mismatch for trusted key " + keyId;
        }
        BankKeyStatus keyStatus = trustedKey.effectiveStatusAt(now);
        if (keyStatus == BankKeyStatus.COMPROMISED || keyStatus == BankKeyStatus.REVOKED) {
            return "Trusted bank key " + keyId + " status is " + keyStatus;
        }
        if (keyStatus == BankKeyStatus.SUPERSEDED) {
            return "Trusted bank key " + keyId + " has been superseded by " + trustedKey.getReplacementKeyId();
        }
        if (keyStatus != BankKeyStatus.ACTIVE
                || request.issuedAt().isBefore(trustedKey.getValidFrom())
                || request.issuedAt().isAfter(trustedKey.getValidUntil())) {
            return "Trusted bank key " + keyId + " is " + keyStatus + " or not valid for issuance timestamp";
        }

        // 1. Ed25519 signature verification
        boolean sigValid = keyCustodyService != null
                ? keyCustodyService.verifySignature(trustedKey.getPublicKeyBase64(), canonicalPayload, request.signature())
                : Ed25519AttestationCrypto.verifySignature(trustedKey.getPublicKeyBase64(), canonicalPayload, request.signature());
        if (!sigValid) {
            return "Invalid Ed25519 signature";
        }

        return null;
    }

    private void persistRejectedAttestation(
            UUID actorUserId,
            String institution,
            UUID snapshotId,
            SubmitBankAttestationRequest request,
            String currency,
            String accountScope,
            String keyId,
            String digest,
            String failureReason) {
        requiresNewTx.executeWithoutResult(status -> {
            BankAttestation rejected = attestationRepository.save(new BankAttestation(
                    UUID.randomUUID(),
                    institution,
                    snapshotId,
                    request.assetAmountMinor(),
                    currency,
                    Boolean.TRUE.equals(request.available()),
                    accountScope,
                    request.issuedAt(),
                    request.expiresAt(),
                    keyId,
                    digest,
                    request.signature().trim(),
                    AttestationStatus.REJECTED,
                    failureReason,
                    actorUserId
            ));

            Map<String, Object> meta = Map.of(
                    "attestationId", rejected.getId().toString(),
                    "snapshotId", snapshotId.toString(),
                    "keyId", keyId,
                    "reason", failureReason
            );
            auditService.recordEvent(
                    actorUserId,
                    "BANK_ATTESTATION_REJECTED",
                    "BANK_ATTESTATION",
                    rejected.getId(),
                    snapshotId.toString(),
                    meta
            );
            outboxService.enqueue(
                    "BANK_ATTESTATION",
                    rejected.getId(),
                    "BANK_ATTESTATION_REJECTED",
                    KafkaTopics.ATTESTATION_EVENTS,
                    snapshotId.toString(),
                    null,
                    request.assetAmountMinor(),
                    currency,
                    meta
            );
        });
    }
}
