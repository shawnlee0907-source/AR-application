import { Navigate, NavLink, Route, Routes } from 'react-router-dom';
import { getToken, setToken } from './api.js';
import Login from './pages/Login.jsx';
import Products from './pages/Products.jsx';
import Orders from './pages/Orders.jsx';

function Shell({ children }) {
  return (
    <div className="shell">
      <header className="topbar">
        <strong>AR Catalog CMS</strong>
        <nav>
          <NavLink to="/" end>Products</NavLink>
          <NavLink to="/orders">Orders</NavLink>
          <button
            className="link"
            onClick={() => {
              setToken(null);
              location.href = '/login';
            }}
          >
            Log out
          </button>
        </nav>
      </header>
      <main>{children}</main>
    </div>
  );
}

function Protected({ children }) {
  if (!getToken()) return <Navigate to="/login" replace />;
  return <Shell>{children}</Shell>;
}

export default function App() {
  return (
    <Routes>
      <Route path="/login" element={<Login />} />
      <Route path="/" element={<Protected><Products /></Protected>} />
      <Route path="/orders" element={<Protected><Orders /></Protected>} />
      <Route path="*" element={<Navigate to="/" replace />} />
    </Routes>
  );
}
