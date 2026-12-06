CREATE FUNCTION fincore_assert_balanced_transaction() RETURNS trigger
LANGUAGE plpgsql AS $$
DECLARE
  target_transaction UUID;
  debit_count BIGINT;
  credit_count BIGINT;
  debit_total NUMERIC(19,2);
  credit_total NUMERIC(19,2);
BEGIN
  IF TG_TABLE_NAME = 'financial_transactions' THEN
    target_transaction := NEW.id;
  ELSIF TG_OP = 'DELETE' THEN
    target_transaction := OLD.transaction_id;
  ELSE
    target_transaction := NEW.transaction_id;
  END IF;

  SELECT COUNT(*) FILTER (WHERE entry_type = 'DEBIT'),
         COUNT(*) FILTER (WHERE entry_type = 'CREDIT'),
         COALESCE(SUM(amount) FILTER (WHERE entry_type = 'DEBIT'), 0),
         COALESCE(SUM(amount) FILTER (WHERE entry_type = 'CREDIT'), 0)
    INTO debit_count, credit_count, debit_total, credit_total
    FROM ledger_entries
   WHERE transaction_id = target_transaction;

  IF debit_count <> 1 OR credit_count <> 1 OR debit_total <> credit_total THEN
    RAISE EXCEPTION 'Transaction % must commit with one balanced debit and credit', target_transaction
      USING ERRCODE = '23514';
  END IF;
  RETURN NULL;
END;
$$;

CREATE CONSTRAINT TRIGGER trg_transaction_balanced_on_post
  AFTER INSERT ON financial_transactions
  DEFERRABLE INITIALLY DEFERRED
  FOR EACH ROW EXECUTE FUNCTION fincore_assert_balanced_transaction();

CREATE CONSTRAINT TRIGGER trg_ledger_balanced_on_change
  AFTER INSERT OR UPDATE OR DELETE ON ledger_entries
  DEFERRABLE INITIALLY DEFERRED
  FOR EACH ROW EXECUTE FUNCTION fincore_assert_balanced_transaction();

CREATE FUNCTION fincore_reject_ledger_mutation() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
  RAISE EXCEPTION 'Posted ledger entries are immutable' USING ERRCODE = '55000';
END;
$$;

CREATE TRIGGER trg_ledger_entries_immutable
  BEFORE UPDATE OR DELETE ON ledger_entries
  FOR EACH ROW EXECUTE FUNCTION fincore_reject_ledger_mutation();

CREATE FUNCTION fincore_assert_account_balance() RETURNS trigger
LANGUAGE plpgsql AS $$
DECLARE
  target_account VARCHAR(24);
  account_balance NUMERIC(19,2);
  journal_balance NUMERIC(19,2);
BEGIN
  IF TG_TABLE_NAME = 'accounts' THEN
    target_account := NEW.account_number;
  ELSIF TG_OP = 'DELETE' THEN
    target_account := OLD.account_ref;
  ELSE
    target_account := NEW.account_ref;
  END IF;

  SELECT balance INTO account_balance
    FROM accounts WHERE account_number = target_account;
  IF NOT FOUND THEN
    RETURN NULL;
  END IF;

  SELECT COALESCE(SUM(CASE WHEN entry_type = 'CREDIT' THEN amount ELSE -amount END), 0)
    INTO journal_balance
    FROM ledger_entries
   WHERE account_ref = target_account;

  IF account_balance <> journal_balance THEN
    RAISE EXCEPTION 'Account % balance does not match its ledger', target_account
      USING ERRCODE = '23514';
  END IF;
  RETURN NULL;
END;
$$;

CREATE CONSTRAINT TRIGGER trg_account_balance_matches_ledger
  AFTER INSERT OR UPDATE ON accounts
  DEFERRABLE INITIALLY DEFERRED
  FOR EACH ROW EXECUTE FUNCTION fincore_assert_account_balance();

CREATE CONSTRAINT TRIGGER trg_ledger_balance_matches_account
  AFTER INSERT OR UPDATE OR DELETE ON ledger_entries
  DEFERRABLE INITIALLY DEFERRED
  FOR EACH ROW EXECUTE FUNCTION fincore_assert_account_balance();
