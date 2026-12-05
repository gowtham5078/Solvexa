import { useEffect, useState } from 'react';
import { extractApiErrorMessage, fetchMyTransactions } from '../api/client';
import { TransactionTable } from '../components/TransactionTable';
import type { TransactionResponse } from '../types/api';

export function TransactionHistoryPage() {
  const [transactions, setTransactions] = useState<TransactionResponse[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    let active = true;
    fetchMyTransactions()
      .then((data) => {
        if (active) {
          setTransactions(data);
          setError(null);
        }
      })
      .catch((err) => {
        if (active) {
          setError(extractApiErrorMessage(err, 'Unable to load transaction history'));
        }
      })
      .finally(() => {
        if (active) {
          setLoading(false);
        }
      });

    return () => {
      active = false;
    };
  }, []);

  return (
    <section className="card">
      <h1>Transaction History</h1>
      <p className="subtitle">All deposits, withdrawals, and transfers involving your accounts.</p>

      {loading && <p>Loading transactions...</p>}
      {!loading && error && <p className="status-error">{error}</p>}
      {!loading && !error && <TransactionTable transactions={transactions} />}
    </section>
  );
}
