ALTER TABLE financial_transactions
  DROP CONSTRAINT financial_transactions_type_check;

ALTER TABLE financial_transactions
  ADD CONSTRAINT financial_transactions_type_check
  CHECK (type IN ('DEPOSIT', 'WITHDRAWAL', 'TRANSFER', 'REVERSAL'));

ALTER TABLE financial_transactions
  ADD COLUMN reversal_of UUID REFERENCES financial_transactions(id);

CREATE UNIQUE INDEX uq_financial_transactions_reversal_of
  ON financial_transactions(reversal_of)
  WHERE reversal_of IS NOT NULL;
