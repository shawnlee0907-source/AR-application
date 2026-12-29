import { useEffect, useState } from 'react';
import { listOrders, updateOrderStatus } from '../api.js';

const STATUSES = ['pending', 'paid', 'processing', 'shipped', 'delivered', 'cancelled'];

export default function Orders() {
  const [orders, setOrders] = useState([]);
  const [filter, setFilter] = useState('');
  const [error, setError] = useState('');
  const [busyId, setBusyId] = useState(null);

  async function refresh(status = filter) {
    try {
      const data = await listOrders(status || undefined);
      setOrders(data.orders);
      setError('');
    } catch (e) {
      setError(e.message);
    }
  }

  useEffect(() => { refresh(filter); }, [filter]);

  async function onStatusChange(order, status) {
    setBusyId(order.id);
    try {
      await updateOrderStatus(order.id, status);
      await refresh();
    } catch (e) {
      setError(e.message);
    } finally {
      setBusyId(null);
    }
  }

  return (
    <div>
      <div className="page-head">
        <h1>Orders</h1>
        <select value={filter} onChange={(e) => setFilter(e.target.value)}>
          <option value="">All statuses</option>
          {STATUSES.map((s) => <option key={s} value={s}>{s}</option>)}
        </select>
      </div>
      {error && <p className="error">{error}</p>}

      <table className="table">
        <thead>
          <tr>
            <th>Order</th>
            <th>Customer</th>
            <th>Items</th>
            <th>Total</th>
            <th>Status</th>
            <th>Placed</th>
          </tr>
        </thead>
        <tbody>
          {orders.map((o) => (
            <tr key={o.id}>
              <td><code>{o.orderNumber}</code></td>
              <td>
                {o.customer.name}
                <br />
                <span className="muted">{o.customer.phone}{o.customer.email ? ` · ${o.customer.email}` : ''}</span>
              </td>
              <td>
                {o.items.map((i) => `${i.quantity}× ${i.name}`).join(', ')}
              </td>
              <td>${o.total.toFixed(2)}</td>
              <td>
                <select
                  value={o.status}
                  disabled={busyId === o.id}
                  onChange={(e) => onStatusChange(o, e.target.value)}
                >
                  {STATUSES.map((s) => <option key={s} value={s}>{s}</option>)}
                </select>
              </td>
              <td className="muted">{new Date(o.createdAt).toLocaleString()}</td>
            </tr>
          ))}
          {orders.length === 0 && (
            <tr><td colSpan="6" className="muted">No orders.</td></tr>
          )}
        </tbody>
      </table>
    </div>
  );
}
