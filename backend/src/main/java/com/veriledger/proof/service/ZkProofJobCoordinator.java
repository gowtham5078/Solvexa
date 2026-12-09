package com.veriledger.proof.service;

import com.veriledger.common.exception.BusinessException;
import com.veriledger.common.exception.ResourceNotFoundException;
import com.veriledger.identity.entity.Role;
import com.veriledger.identity.security.UserPrincipal;
import com.veriledger.proof.dto.ProofJobStatusResponse;
import com.veriledger.proof.dto.ProofRecordResponse;
import com.veriledger.redis.RedisProofJobService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

@Service
public class ZkProofJobCoordinator {

    private static final Logger log = LoggerFactory.getLogger(ZkProofJobCoordinator.class);

    private final ZkProofService zkProofService;
    private final RedisProofJobService proofJobService;
    private final Executor zkProofJobExecutor;

    public ZkProofJobCoordinator(
            ZkProofService zkProofService,
            RedisProofJobService proofJobService,
            @Qualifier("zkProofJobExecutor") Executor zkProofJobExecutor) {
        this.zkProofService = zkProofService;
        this.proofJobService = proofJobService;
        this.zkProofJobExecutor = zkProofJobExecutor;
    }

    public ProofJobStatusResponse submitAsyncProofGeneration(UUID actorUserId, UUID snapshotId) {
        zkProofService.validateProofGenerationEligibility(snapshotId);
        ProofJobStatusResponse queued = proofJobService.createQueuedJob(snapshotId, actorUserId);

        try {
            CompletableFuture.runAsync(() -> executeJob(queued.jobId(), actorUserId, snapshotId), zkProofJobExecutor);
        } catch (java.util.concurrent.RejectedExecutionException ex) {
            proofJobService.markFailed(queued.jobId(), "Prover queue saturated; please retry later");
            throw new BusinessException("ZK prover queue is saturated; please retry shortly",
                    HttpStatus.SERVICE_UNAVAILABLE);
        }
        return queued;
    }

    public ProofJobStatusResponse getJobStatus(UUID jobId, UserPrincipal principal) {
        ProofJobStatusResponse job = proofJobService.getJob(jobId)
                .orElseThrow(() -> new ResourceNotFoundException("Proof job not found or expired"));

        boolean privileged = principal.getRole() == Role.ADMIN || principal.getRole() == Role.AUDITOR;
        boolean owner = job.requestedBy() != null && job.requestedBy().equals(principal.getId());
        if (!privileged && !owner) {
            throw new BusinessException("Not authorized to inspect proof job status", HttpStatus.FORBIDDEN);
        }
        return job;
    }

    void executeJob(UUID jobId, UUID actorUserId, UUID snapshotId) {
        try {
            proofJobService.markProcessing(jobId, "Generating Groth16 zero-knowledge solvency proof");
            ProofRecordResponse generated = zkProofService.generateSolvencyProof(actorUserId, snapshotId);
            proofJobService.markCompleted(jobId, generated.id());
        } catch (Exception ex) {
            log.warn("Async ZK proof job {} failed for snapshot {}: {}", jobId, snapshotId, ex.getMessage());
            proofJobService.markFailed(jobId, ex.getMessage());
        }
    }
}
