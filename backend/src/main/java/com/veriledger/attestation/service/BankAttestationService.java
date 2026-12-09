package com.veriledger.attestation.service;

import com.veriledger.attestation.dto.BankAttestationResponse;
import com.veriledger.attestation.dto.BankTrustedKeyResponse;
import com.veriledger.attestation.dto.RegisterBankKeyRequest;
import com.veriledger.attestation.dto.RotateBankKeyRequest;
import com.veriledger.attestation.dto.SubmitBankAttestationRequest;

import java.util.List;
import java.util.UUID;

public interface BankAttestationService {

    BankTrustedKeyResponse registerTrustedKey(UUID actorUserId, RegisterBankKeyRequest request);

    BankTrustedKeyResponse rotateTrustedKey(UUID actorUserId, String existingKeyId, RotateBankKeyRequest request);

    BankTrustedKeyResponse revokeTrustedKey(UUID actorUserId, String keyId, String reason);

    BankTrustedKeyResponse markKeyCompromised(UUID actorUserId, String keyId, String reason);

    List<BankTrustedKeyResponse> listTrustedKeys();

    BankAttestationResponse submitAndVerifyAttestation(UUID actorUserId, SubmitBankAttestationRequest request);

    BankAttestationResponse revokeAttestation(UUID actorUserId, UUID attestationId, String reason);

    List<BankAttestationResponse> listSnapshotAttestations(UUID snapshotId);

    BankAttestationResponse getActiveAttestationForSnapshot(UUID snapshotId);
}
