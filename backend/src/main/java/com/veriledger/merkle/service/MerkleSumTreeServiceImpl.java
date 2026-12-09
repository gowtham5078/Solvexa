package com.veriledger.merkle.service;

import com.veriledger.account.entity.Account;
import com.veriledger.account.repository.AccountRepository;
import com.veriledger.anchoring.dto.AnchorVerificationResponse;
import com.veriledger.anchoring.service.AnchoringService;
import com.veriledger.audit.service.AuditService;
import com.veriledger.auditor.repository.AuditorAssignmentRepository;
import com.veriledger.common.exception.BusinessException;
import com.veriledger.common.exception.ResourceNotFoundException;
import com.veriledger.identity.entity.Role;
import com.veriledger.merkle.crypto.PoseidonBn254;
import com.veriledger.merkle.dto.AnchorComparisonResponse;
import com.veriledger.merkle.dto.MerkleInclusionProofResponse;
import com.veriledger.merkle.dto.MerkleNodeView;
import com.veriledger.merkle.dto.MerkleProofStep;
import com.veriledger.merkle.dto.MerkleTreeResponse;
import com.veriledger.merkle.dto.MerkleTreeStructureResponse;
import com.veriledger.merkle.dto.ProofVerificationResult;
import com.veriledger.merkle.entity.MerkleLeaf;
import com.veriledger.merkle.entity.MerkleNode;
import com.veriledger.merkle.entity.MerkleTree;
import com.veriledger.merkle.repository.MerkleLeafRepository;
import com.veriledger.merkle.repository.MerkleNodeRepository;
import com.veriledger.merkle.repository.MerkleTreeRepository;
import com.veriledger.snapshot.entity.FinancialSnapshot;
import com.veriledger.snapshot.entity.SnapshotBalance;
import com.veriledger.snapshot.entity.SnapshotReviewStatus;
import com.veriledger.snapshot.entity.SnapshotStatus;
import com.veriledger.snapshot.repository.FinancialSnapshotRepository;
import com.veriledger.snapshot.repository.SnapshotBalanceRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class MerkleSumTreeServiceImpl implements MerkleSumTreeService {

    private static final int MIN_PADDED_LEAVES = 16;
    public static final long MAX_CIRCUIT_AMOUNT_MINOR = (1L << 62) - 1; // Fixed depth 4 for <= 16 customers (ZK circuit alignment)

    private final MerkleTreeRepository treeRepository;
    private final MerkleNodeRepository nodeRepository;
    private final MerkleLeafRepository leafRepository;
    private final FinancialSnapshotRepository snapshotRepository;
    private final SnapshotBalanceRepository snapshotBalanceRepository;
    private final AccountRepository accountRepository;
    private final AnchoringService anchoringService;
    private final AuditService auditService;
    private final AuditorAssignmentRepository auditorAssignmentRepository;

    public MerkleSumTreeServiceImpl(
            MerkleTreeRepository treeRepository,
            MerkleNodeRepository nodeRepository,
            MerkleLeafRepository leafRepository,
            FinancialSnapshotRepository snapshotRepository,
            SnapshotBalanceRepository snapshotBalanceRepository,
            AccountRepository accountRepository,
            AnchoringService anchoringService,
            AuditService auditService,
            AuditorAssignmentRepository auditorAssignmentRepository) {
        this.treeRepository = treeRepository;
        this.nodeRepository = nodeRepository;
        this.leafRepository = leafRepository;
        this.snapshotRepository = snapshotRepository;
        this.snapshotBalanceRepository = snapshotBalanceRepository;
        this.accountRepository = accountRepository;
        this.anchoringService = anchoringService;
        this.auditService = auditService;
        this.auditorAssignmentRepository = auditorAssignmentRepository;
    }

    @Override
    @Transactional
    public MerkleTreeResponse buildTreeForSnapshot(UUID actorUserId, UUID snapshotId) {
        FinancialSnapshot snapshot = snapshotRepository.findById(snapshotId)
                .orElseThrow(() -> new ResourceNotFoundException("Snapshot not found"));

        if (snapshot.getStatus() != SnapshotStatus.COMPLETED || !snapshot.isReconciliationPassed()) {
            throw new BusinessException("Snapshot must be reconciled COMPLETED before building Merkle Sum Tree",
                    HttpStatus.UNPROCESSABLE_ENTITY);
        }
        if (snapshot.getReviewStatus() != SnapshotReviewStatus.APPROVED
                && snapshot.getReviewStatus() != SnapshotReviewStatus.ELIGIBLE_FOR_PROOF) {
            throw new BusinessException(
                    "Snapshot must be APPROVED or ELIGIBLE_FOR_PROOF before building Merkle Sum Tree (current: "
                            + snapshot.getReviewStatus() + ")",
                    HttpStatus.UNPROCESSABLE_ENTITY
            );
        }
        if (treeRepository.existsBySnapshotId(snapshotId)) {
            throw new BusinessException("Merkle Sum Tree already exists for snapshot " + snapshotId, HttpStatus.CONFLICT);
        }

        List<SnapshotBalance> balances = snapshotBalanceRepository.findAllBySnapshotIdOrderByAccountNumberAsc(snapshotId);
        int customerCount = balances.size();
        int paddedLeafCount = computePaddedLeafCount(customerCount);
        int depth = Integer.numberOfTrailingZeros(paddedLeafCount);

        UUID treeId = UUID.randomUUID();
        List<MerkleNode> currentLevelNodes = new ArrayList<>(paddedLeafCount);
        List<MerkleLeaf> allLeaves = new ArrayList<>(paddedLeafCount);
        List<MerkleNode> allNodes = new ArrayList<>(paddedLeafCount * 2 - 1);

        for (int i = 0; i < paddedLeafCount; i++) {
            UUID nodeId = UUID.randomUUID();
            if (i < customerCount) {
                SnapshotBalance sb = balances.get(i);
                long bal = sb.getBalanceMinor();
                if (bal < 0 || bal > MAX_CIRCUIT_AMOUNT_MINOR) {
                    throw new BusinessException(
                            "Customer balance exceeds 62-bit circuit range: " + bal,
                            HttpStatus.UNPROCESSABLE_ENTITY);
                }
                String saltHex = PoseidonBn254.randomSaltHex();
                String leafHash = PoseidonBn254.hashCustomerLeaf(snapshotId, sb.getAccount().getId(), bal, saltHex);

                MerkleNode leafNode = new MerkleNode(nodeId, treeId, 0, i, leafHash, bal, null, null);
                currentLevelNodes.add(leafNode);
                allNodes.add(leafNode);
                allLeaves.add(new MerkleLeaf(
                        UUID.randomUUID(),
                        treeId,
                        nodeId,
                        sb.getAccount().getId(),
                        i,
                        bal,
                        saltHex,
                        leafHash,
                        false
                ));
            } else {
                String emptyHash = PoseidonBn254.hashEmptyLeaf(snapshotId);
                MerkleNode emptyNode = new MerkleNode(nodeId, treeId, 0, i, emptyHash, 0L, null, null);
                currentLevelNodes.add(emptyNode);
                allNodes.add(emptyNode);
                allLeaves.add(new MerkleLeaf(
                        UUID.randomUUID(),
                        treeId,
                        nodeId,
                        null,
                        i,
                        0L,
                        "0".repeat(64),
                        emptyHash,
                        true
                ));
            }
        }

        for (int level = 1; level <= depth; level++) {
            List<MerkleNode> nextLevel = new ArrayList<>(currentLevelNodes.size() / 2);
            for (int idx = 0; idx < currentLevelNodes.size() / 2; idx++) {
                MerkleNode left = currentLevelNodes.get(2 * idx);
                MerkleNode right = currentLevelNodes.get(2 * idx + 1);
                long parentSum = Math.addExact(left.getNodeSumMinor(), right.getNodeSumMinor());
                if (parentSum > MAX_CIRCUIT_AMOUNT_MINOR) {
                    throw new BusinessException(
                            "Aggregate Merkle node sum exceeds 62-bit circuit range bound (" + parentSum + ")",
                            HttpStatus.UNPROCESSABLE_ENTITY
                    );
                }
                String parentHash = PoseidonBn254.hashParentNode(
                        left.getNodeHash(), left.getNodeSumMinor(),
                        right.getNodeHash(), right.getNodeSumMinor()
                );
                MerkleNode parent = new MerkleNode(
                        UUID.randomUUID(),
                        treeId,
                        level,
                        idx,
                        parentHash,
                        parentSum,
                        left.getId(),
                        right.getId()
                );
                nextLevel.add(parent);
                allNodes.add(parent);
            }
            currentLevelNodes = nextLevel;
        }

        MerkleNode rootNode = currentLevelNodes.getFirst();
        if (rootNode.getNodeSumMinor() != snapshot.getTotalLiabilitiesMinor()) {
            throw new IllegalStateException("Merkle root sum does not match snapshot total liabilities");
        }

        MerkleTree savedTree = treeRepository.save(new MerkleTree(
                treeId,
                snapshotId,
                rootNode.getNodeHash(),
                rootNode.getNodeSumMinor(),
                paddedLeafCount,
                customerCount,
                depth,
                PoseidonBn254.HASH_ALGORITHM,
                actorUserId
        ));
        nodeRepository.saveAll(allNodes);
        leafRepository.saveAll(allLeaves);

        auditService.recordEvent(
                actorUserId,
                "MERKLE_TREE_BUILT",
                "MERKLE_TREE",
                savedTree.getId(),
                snapshotId.toString(),
                Map.of(
                        "treeId", savedTree.getId().toString(),
                        "snapshotId", snapshotId.toString(),
                        "rootHash", savedTree.getRootHash(),
                        "rootSumMinor", savedTree.getRootSumMinor(),
                        "leafCount", paddedLeafCount,
                        "customerCount", customerCount,
                        "treeDepth", depth
                )
        );

        return MerkleTreeResponse.from(savedTree);
    }

    @Override
    @Transactional(readOnly = true)
    public MerkleTreeResponse getTreeForSnapshot(UUID snapshotId) {
        MerkleTree tree = treeRepository.findBySnapshotId(snapshotId)
                .orElseThrow(() -> new ResourceNotFoundException("Merkle Sum Tree not found for snapshot " + snapshotId));
        return MerkleTreeResponse.from(tree);
    }

    @Override
    @Transactional(readOnly = true)
    public MerkleInclusionProofResponse getCustomerInclusionProof(
            UUID snapshotId,
            UUID accountId,
            UUID requesterId,
            Role requesterRole) {
        Account account = accountRepository.findWithUserById(accountId)
                .orElseThrow(() -> new ResourceNotFoundException("Account not found"));
        boolean privileged = requesterRole == Role.ADMIN;
        if (!privileged && !account.getUser().getId().equals(requesterId)) {
            throw new BusinessException("You do not have permission to view this account's inclusion proof",
                    HttpStatus.FORBIDDEN);
        }

        MerkleTree tree = treeRepository.findBySnapshotId(snapshotId)
                .orElseThrow(() -> new ResourceNotFoundException("Merkle Sum Tree not found for snapshot " + snapshotId));
        MerkleLeaf leaf = leafRepository.findByTreeIdAndAccountId(tree.getId(), accountId)
                .orElseThrow(() -> new ResourceNotFoundException("Account is not present in snapshot Merkle tree"));

        List<MerkleNode> nodes = nodeRepository.findAllByTreeIdOrderByNodeLevelAscNodeIndexAsc(tree.getId());
        Map<String, MerkleNode> nodeByLevelIdx = new HashMap<>(nodes.size());
        for (MerkleNode n : nodes) {
            nodeByLevelIdx.put(n.getNodeLevel() + ":" + n.getNodeIndex(), n);
        }

        List<MerkleProofStep> siblings = new ArrayList<>(tree.getTreeDepth());
        int currentIndex = leaf.getLeafIndex();
        for (int level = 0; level < tree.getTreeDepth(); level++) {
            int siblingIndex = currentIndex ^ 1;
            boolean siblingOnLeft = (currentIndex % 2 == 1);
            MerkleNode sibling = nodeByLevelIdx.get(level + ":" + siblingIndex);
            if (sibling == null) {
                throw new IllegalStateException("Missing Merkle sibling node at level " + level + " index " + siblingIndex);
            }
            siblings.add(new MerkleProofStep(
                    level,
                    siblingIndex,
                    siblingOnLeft,
                    sibling.getNodeHash(),
                    sibling.getNodeSumMinor()
            ));
            currentIndex = currentIndex / 2;
        }

        return new MerkleInclusionProofResponse(
                snapshotId,
                tree.getId(),
                accountId,
                leaf.getLeafIndex(),
                leaf.getBalanceMinor(),
                leaf.getSaltHex(),
                leaf.getLeafHash(),
                tree.getRootHash(),
                tree.getRootSumMinor(),
                tree.getTreeDepth(),
                tree.getHashAlgorithm(),
                siblings
        );
    }

    @Override
    @Transactional(readOnly = true)
    public ProofVerificationResult verifyInclusionProof(MerkleInclusionProofResponse proof) {
        if (proof == null || proof.siblings() == null || proof.siblings().size() != proof.treeDepth() || proof.snapshotId() == null) {
            return new ProofVerificationResult(false, "", 0L, "Invalid proof structure or sibling path length");
        }
        if (proof.balanceMinor() < 0 || proof.balanceMinor() > MAX_CIRCUIT_AMOUNT_MINOR) {
            return new ProofVerificationResult(false, "", 0L, "Balance must be between 0 and 62-bit circuit max");
        }
        if (!PoseidonBn254.HASH_ALGORITHM.equals(proof.hashAlgorithm())) {
            return new ProofVerificationResult(false, "", 0L, "Unsupported Merkle hash algorithm: " + proof.hashAlgorithm());
        }

        MerkleTree committedTree = treeRepository.findBySnapshotId(proof.snapshotId()).orElse(null);
        if (committedTree == null) {
            return new ProofVerificationResult(false, "", 0L, "Committed Merkle Sum Tree not found for snapshot " + proof.snapshotId());
        }
        if (!committedTree.getRootHash().equalsIgnoreCase(proof.rootHash())
                || committedTree.getRootSumMinor() != proof.rootSumMinor()
                || committedTree.getTreeDepth() != proof.treeDepth()) {
            return new ProofVerificationResult(false, "", 0L, "Submitted root or depth does not match committed snapshot Merkle tree");
        }

        String recomputedLeafHash;
        try {
            recomputedLeafHash = PoseidonBn254.hashCustomerLeaf(
                    proof.snapshotId(), proof.accountId(), proof.balanceMinor(), proof.saltHex()
            );
        } catch (RuntimeException ex) {
            return new ProofVerificationResult(false, "", 0L, "Invalid leaf parameters: " + ex.getMessage());
        }

        if (!recomputedLeafHash.equalsIgnoreCase(proof.leafHash())) {
            return new ProofVerificationResult(false, recomputedLeafHash, proof.balanceMinor(),
                    "Leaf commitment hash mismatch (balance, salt, accountId, or snapshotId tampered)");
        }

        String runningHash = recomputedLeafHash;
        long runningSum = proof.balanceMinor();

        for (int expectedLevel = 0; expectedLevel < proof.siblings().size(); expectedLevel++) {
            MerkleProofStep step = proof.siblings().get(expectedLevel);
            if (step.level() != expectedLevel) {
                return new ProofVerificationResult(false, runningHash, runningSum,
                        "Invalid sibling level sequence at step " + expectedLevel);
            }
            if (step.siblingSumMinor() < 0 || step.siblingSumMinor() > MAX_CIRCUIT_AMOUNT_MINOR) {
                return new ProofVerificationResult(false, runningHash, runningSum, "Sibling sum out of valid 62-bit range");
            }
            String leftHash = step.siblingOnLeft() ? step.siblingHash() : runningHash;
            long leftSum = step.siblingOnLeft() ? step.siblingSumMinor() : runningSum;
            String rightHash = step.siblingOnLeft() ? runningHash : step.siblingHash();
            long rightSum = step.siblingOnLeft() ? runningSum : step.siblingSumMinor();

            try {
                runningSum = Math.addExact(leftSum, rightSum);
                if (runningSum > MAX_CIRCUIT_AMOUNT_MINOR) {
                    return new ProofVerificationResult(false, runningHash, runningSum, "Aggregate node sum exceeds 62-bit circuit bound");
                }
                runningHash = PoseidonBn254.hashParentNode(leftHash, leftSum, rightHash, rightSum);
            } catch (RuntimeException ex) {
                return new ProofVerificationResult(false, runningHash, runningSum,
                        "Invalid parent node computation: " + ex.getMessage());
            }
        }

        boolean matches = runningHash.equalsIgnoreCase(committedTree.getRootHash())
                && runningSum == committedTree.getRootSumMinor();
        String msg = matches
                ? "Customer balance inclusion proof verified against committed Poseidon Merkle Sum Tree root"
                : "Merkle root or aggregate sum mismatch (computed root=" + runningHash + ", sum=" + runningSum + ")";
        return new ProofVerificationResult(matches, runningHash, runningSum, msg);
    }

    @Override
    @Transactional
    public AnchorComparisonResponse compareWithExternalAnchor(UUID actorUserId, UUID snapshotId) {
        FinancialSnapshot snapshot = snapshotRepository.findById(snapshotId)
                .orElseThrow(() -> new ResourceNotFoundException("Snapshot not found"));
        MerkleTree tree = treeRepository.findBySnapshotId(snapshotId)
                .orElseThrow(() -> new ResourceNotFoundException("Merkle Sum Tree not found for snapshot " + snapshotId));
        List<MerkleLeaf> leaves = leafRepository.findAllByTreeIdOrderByLeafIndexAsc(tree.getId());

        if (leaves.size() != tree.getLeafCount()) {
            return recordMismatch(actorUserId, snapshot, tree, "", 0L,
                    "Stored leaf count (" + leaves.size() + ") does not match tree leafCount (" + tree.getLeafCount() + ")");
        }

        List<LevelNode> current = new ArrayList<>(leaves.size());
        for (MerkleLeaf leaf : leaves) {
            String expectedHash = leaf.isEmptyLeaf()
                    ? PoseidonBn254.hashEmptyLeaf(snapshotId)
                    : PoseidonBn254.hashCustomerLeaf(snapshotId, leaf.getAccountId(), leaf.getBalanceMinor(), leaf.getSaltHex());
            if (!expectedHash.equalsIgnoreCase(leaf.getLeafHash())) {
                return recordMismatch(actorUserId, snapshot, tree, expectedHash, leaf.getBalanceMinor(),
                        "Leaf commitment tampering detected at leafIndex=" + leaf.getLeafIndex());
            }
            current.add(new LevelNode(expectedHash, leaf.getBalanceMinor()));
        }

        while (current.size() > 1) {
            List<LevelNode> next = new ArrayList<>(current.size() / 2);
            for (int i = 0; i < current.size() / 2; i++) {
                LevelNode left = current.get(2 * i);
                LevelNode right = current.get(2 * i + 1);
                long sum = Math.addExact(left.sum(), right.sum());
                String hash = PoseidonBn254.hashParentNode(left.hash(), left.sum(), right.hash(), right.sum());
                next.add(new LevelNode(hash, sum));
            }
            current = next;
        }

        LevelNode recomputedRoot = current.getFirst();
        if (!recomputedRoot.hash().equalsIgnoreCase(tree.getRootHash())
                || recomputedRoot.sum() != tree.getRootSumMinor()) {
            return recordMismatch(actorUserId, snapshot, tree, recomputedRoot.hash(), recomputedRoot.sum(),
                    "Recomputed root differs from persisted MerkleTree root");
        }

        if (recomputedRoot.sum() != snapshot.getTotalLiabilitiesMinor()) {
            return recordMismatch(actorUserId, snapshot, tree, recomputedRoot.hash(), recomputedRoot.sum(),
                    "Recomputed Merkle root sum (" + recomputedRoot.sum()
                            + ") != snapshot total liabilities (" + snapshot.getTotalLiabilitiesMinor() + ")");
        }

        AnchorVerificationResponse anchorVerify = anchoringService.verifySnapshotMerkleAnchor(
                snapshotId, recomputedRoot.hash()
        );
        if (!anchorVerify.valid()) {
            return recordMismatch(actorUserId, snapshot, tree, recomputedRoot.hash(), recomputedRoot.sum(),
                    anchorVerify.message());
        }

        tree.recordAnchorMatch(true);
        treeRepository.save(tree);
        auditService.recordEvent(
                actorUserId,
                "MERKLE_ANCHOR_VERIFIED",
                "MERKLE_TREE",
                tree.getId(),
                snapshotId.toString(),
                Map.of(
                        "snapshotId", snapshotId.toString(),
                        "rootHash", recomputedRoot.hash(),
                        "rootSumMinor", recomputedRoot.sum(),
                        "matched", true
                )
        );

        return new AnchorComparisonResponse(
                true,
                snapshotId,
                tree.getId(),
                recomputedRoot.hash(),
                recomputedRoot.sum(),
                snapshot.getTotalLiabilitiesMinor(),
                "Recomputed Merkle Sum Tree root and sum match external anchor and snapshot liabilities",
                Instant.now()
        );
    }

    @Override
    @Transactional(readOnly = true)
    public MerkleTreeStructureResponse getTreeStructure(UUID snapshotId, UUID requesterId, Role requesterRole) {
        if (requesterRole != Role.ADMIN) {
            if (requesterRole != Role.AUDITOR
                    || !auditorAssignmentRepository.existsByAuditorIdAndSnapshotId(requesterId, snapshotId)) {
                throw new BusinessException("Not authorized to inspect Merkle tree structure for this snapshot",
                        HttpStatus.FORBIDDEN);
            }
        }
        MerkleTree tree = treeRepository.findBySnapshotId(snapshotId)
                .orElseThrow(() -> new ResourceNotFoundException("Merkle Sum Tree not found for snapshot " + snapshotId));
        List<MerkleNode> nodes = nodeRepository.findAllByTreeIdOrderByNodeLevelAscNodeIndexAsc(tree.getId());
        List<MerkleLeaf> leaves = leafRepository.findAllByTreeIdOrderByLeafIndexAsc(tree.getId());
        Map<UUID, Boolean> emptyByNodeId = new HashMap<>();
        for (MerkleLeaf leaf : leaves) {
            emptyByNodeId.put(leaf.getNodeId(), leaf.isEmptyLeaf());
        }

        // Preserve individual customer privacy: redact individual leaf (level 0) balances for auditors
        boolean redactLeafSums = requesterRole != Role.ADMIN;
        List<MerkleNodeView> nodeViews = nodes.stream()
                .map(n -> {
                    boolean isLeaf = n.getNodeLevel() == 0;
                    boolean redactThis = redactLeafSums && isLeaf;
                    return new MerkleNodeView(
                            n.getId(),
                            n.getNodeLevel(),
                            n.getNodeIndex(),
                            n.getNodeHash(),
                            redactThis ? null : n.getNodeSumMinor(),
                            n.getLeftChildId(),
                            n.getRightChildId(),
                            redactThis,
                            isLeaf ? emptyByNodeId.get(n.getId()) : null
                    );
                })
                .toList();

        return new MerkleTreeStructureResponse(MerkleTreeResponse.from(tree), redactLeafSums, nodeViews);
    }

    private AnchorComparisonResponse recordMismatch(
            UUID actorUserId,
            FinancialSnapshot snapshot,
            MerkleTree tree,
            String recomputedRoot,
            long recomputedSum,
            String reason) {
        tree.recordAnchorMatch(false);
        treeRepository.save(tree);
        auditService.recordEvent(
                actorUserId,
                "MERKLE_ANCHOR_MISMATCH",
                "MERKLE_TREE",
                tree.getId(),
                snapshot.getId().toString(),
                Map.of(
                        "snapshotId", snapshot.getId().toString(),
                        "recomputedRoot", recomputedRoot,
                        "recomputedSumMinor", recomputedSum,
                        "reason", reason
                )
        );
        return new AnchorComparisonResponse(
                false,
                snapshot.getId(),
                tree.getId(),
                recomputedRoot,
                recomputedSum,
                snapshot.getTotalLiabilitiesMinor(),
                reason,
                Instant.now()
        );
    }

    private static int computePaddedLeafCount(int customerCount) {
        int target = Math.max(MIN_PADDED_LEAVES, customerCount);
        int power = 1;
        while (power < target) {
            power <<= 1;
        }
        return power;
    }

    private record LevelNode(String hash, long sum) {
    }
}
