// API client for the Express backend.
// In dev, Vite proxies /api -> http://localhost:3000 (see vite.config.js).
// For a production build, set VITE_API_URL=e.g. http://192.168.1.10:3000
const BASE = import.meta.env.VITE_API_URL || '';

const TOKEN_KEY = 'cms_token';

export const getToken = () => localStorage.getItem(TOKEN_KEY);
export const setToken = (t) => (t ? localStorage.setItem(TOKEN_KEY, t) : localStorage.removeItem(TOKEN_KEY));

export async function api(path, { method = 'GET', body, formData } = {}) {
  const headers = {};
  const token = getToken();
  if (token) headers.Authorization = `Bearer ${token}`;

  let payload;
  if (formData) {
    payload = formData; // browser sets multipart boundary
  } else if (body !== undefined) {
    headers['Content-Type'] = 'application/json';
    payload = JSON.stringify(body);
  }

  const res = await fetch(`${BASE}${path}`, { method, headers, body: payload });

  if (res.status === 401) {
    setToken(null);
    if (location.pathname !== '/login') location.href = '/login';
    throw new Error('unauthorized');
  }

  const data = await res.json().catch(() => ({}));
  if (!res.ok) {
    const err = new Error(data.error || `HTTP ${res.status}`);
    err.data = data;
    throw err;
  }
  return data;
}

export async function login(username, password) {
  const res = await fetch(`${BASE}/api/auth/login`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ username, password }),
  });
  const data = await res.json().catch(() => ({}));
  if (!res.ok) throw new Error(data.error || 'login_failed');
  setToken(data.token);
  return data;
}

export const listModels = () => api('/api/models');
export const uploadModel = (formData) => api('/api/models', { method: 'POST', formData });
export const updateModel = (id, patch) => api(`/api/models/${id}`, { method: 'PATCH', body: patch });
export const deleteModel = (id) => api(`/api/models/${id}`, { method: 'DELETE' });

export const listOrders = (status) => api(`/api/orders${status ? `?status=${status}` : ''}`);
export const updateOrderStatus = (id, status) =>
  api(`/api/orders/${id}`, { method: 'PATCH', body: { status } });
