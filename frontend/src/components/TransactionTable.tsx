import type { TransactionResponse } from '../types/api';
import { formatMinorUnits } from '../utils/currency';

interface TransactionTableProps {
  transactions: TransactionResponse[];
}

export function TransactionTable({ transactions }: TransactionTableProps) {
  if (transactions.length === 0) {
    return <p className="subtitle">No transactions recorded yet.</p>;
  }

  return (
    <div className="table-wrap">
      <table className="data-table">
        <thead>
          <tr>
            <th>Date</th>
            <th>Type</th>
            <th>Source Account</th>
            <th>Destination Account</th>
            <th>Amount</th>
            <th>Status</th>
            <th>Idempotency Key</th>
          </tr>
        </thead>
        <tbody>
          {transactions.map((tx) => (
            <tr key={tx.id}>
              <td>{new Date(tx.createdAt).toLocaleString()}</td>
              <td>{tx.transactionType}</td>
              <td className="mono">{tx.sourceAccountNumber ?? 'Bank Cash'}</td>
              <td className="mono">{tx.destinationAccountNumber ?? 'Bank Cash'}</td>
              <td>{formatMinorUnits(tx.amountMinor, tx.currency)}</td>
              <td>
                <span className="badge-up">{tx.status}</span>
              </td>
              <td className="mono">{tx.idempotencyKey.slice(0, 12)}...</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}
