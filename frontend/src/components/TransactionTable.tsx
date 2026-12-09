import type { TransactionResponse } from '../types/api';
import { formatMinorUnits } from '../utils/currency';
import { StatusBadge } from './StatusBadge';

interface TransactionTableProps {
  transactions: TransactionResponse[];
  onSelectTransaction?: (tx: TransactionResponse) => void;
}

export function TransactionTable({ transactions, onSelectTransaction }: TransactionTableProps) {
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
            <th className="num">Amount</th>
            <th>Status</th>
            <th>Idempotency Key</th>
          </tr>
        </thead>
        <tbody>
          {transactions.map((tx) => (
            <tr
              key={tx.id}
              className={onSelectTransaction ? 'clickable' : undefined}
              onClick={onSelectTransaction ? () => onSelectTransaction(tx) : undefined}
            >
              <td>{new Date(tx.createdAt).toLocaleString()}</td>
              <td>{tx.transactionType}</td>
              <td className="mono">{tx.sourceAccountNumber ?? 'Bank Cash'}</td>
              <td className="mono">{tx.destinationAccountNumber ?? 'Bank Cash'}</td>
              <td className="num">{formatMinorUnits(tx.amountMinor, tx.currency)}</td>
              <td>
                <StatusBadge status={tx.status} />
              </td>
              <td className="mono">{tx.idempotencyKey.slice(0, 12)}...</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}
