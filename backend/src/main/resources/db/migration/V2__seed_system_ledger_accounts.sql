-- V2: Seed system Bank Cash Asset ledger account for INR

INSERT INTO ledger_accounts (id, account_name, account_type, owner_account_id, currency, status, created_at)
VALUES (
    '00000000-0000-0000-0000-000000000001',
    'SYSTEM_BANK_CASH_ASSET_INR',
    'BANK_CASH_ASSET',
    NULL,
    'INR',
    'ACTIVE',
    CURRENT_TIMESTAMP
);
