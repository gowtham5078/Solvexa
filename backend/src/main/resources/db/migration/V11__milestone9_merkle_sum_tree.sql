-- V11: Milestone 9 - Poseidon BN254 Merkle Sum Tree persistence

CREATE TABLE merkle_trees (
    id UUID PRIMARY KEY,
    snapshot_id UUID NOT NULL,
    root_hash VARCHAR(64) NOT NULL,
    root_sum_minor BIGINT NOT NULL,
    leaf_count INTEGER NOT NULL,
    customer_count INTEGER NOT NULL,
    tree_depth INTEGER NOT NULL,
    hash_algorithm VARCHAR(48) NOT NULL,
    anchor_match BOOLEAN NULL,
    created_by UUID NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uk_merkle_trees_snapshot UNIQUE (snapshot_id),
    CONSTRAINT fk_merkle_trees_snapshot FOREIGN KEY (snapshot_id) REFERENCES financial_snapshots (id),
    CONSTRAINT fk_merkle_trees_created_by FOREIGN KEY (created_by) REFERENCES users (id),
    CONSTRAINT chk_merkle_trees_root_len CHECK (CHAR_LENGTH(root_hash) = 64),
    CONSTRAINT chk_merkle_trees_sum_non_neg CHECK (root_sum_minor >= 0),
    CONSTRAINT chk_merkle_trees_leaf_count CHECK (leaf_count >= 2),
    CONSTRAINT chk_merkle_trees_depth CHECK (tree_depth >= 1)
);

CREATE TABLE merkle_nodes (
    id UUID PRIMARY KEY,
    tree_id UUID NOT NULL,
    node_level INTEGER NOT NULL,
    node_index INTEGER NOT NULL,
    node_hash VARCHAR(64) NOT NULL,
    node_sum_minor BIGINT NOT NULL,
    left_child_id UUID NULL,
    right_child_id UUID NULL,
    CONSTRAINT fk_merkle_nodes_tree FOREIGN KEY (tree_id) REFERENCES merkle_trees (id),
    CONSTRAINT uk_merkle_nodes_tree_level_idx UNIQUE (tree_id, node_level, node_index),
    CONSTRAINT chk_merkle_nodes_hash_len CHECK (CHAR_LENGTH(node_hash) = 64),
    CONSTRAINT chk_merkle_nodes_sum_non_neg CHECK (node_sum_minor >= 0)
);

CREATE INDEX idx_merkle_nodes_tree_level ON merkle_nodes (tree_id, node_level);

CREATE TABLE merkle_leaves (
    id UUID PRIMARY KEY,
    tree_id UUID NOT NULL,
    node_id UUID NOT NULL,
    account_id UUID NULL,
    leaf_index INTEGER NOT NULL,
    balance_minor BIGINT NOT NULL,
    salt_hex VARCHAR(64) NOT NULL,
    leaf_hash VARCHAR(64) NOT NULL,
    empty_leaf BOOLEAN NOT NULL,
    CONSTRAINT fk_merkle_leaves_tree FOREIGN KEY (tree_id) REFERENCES merkle_trees (id),
    CONSTRAINT fk_merkle_leaves_node FOREIGN KEY (node_id) REFERENCES merkle_nodes (id),
    CONSTRAINT fk_merkle_leaves_account FOREIGN KEY (account_id) REFERENCES accounts (id),
    CONSTRAINT uk_merkle_leaves_tree_idx UNIQUE (tree_id, leaf_index),
    CONSTRAINT chk_merkle_leaves_hash_len CHECK (CHAR_LENGTH(leaf_hash) = 64),
    CONSTRAINT chk_merkle_leaves_salt_len CHECK (CHAR_LENGTH(salt_hex) = 64),
    CONSTRAINT chk_merkle_leaves_bal_non_neg CHECK (balance_minor >= 0)
);

CREATE INDEX idx_merkle_leaves_account ON merkle_leaves (tree_id, account_id);
