import jwt from 'jsonwebtoken';
import crypto from 'node:crypto';

const username = process.env.MERCHANT_USERNAME || 'merchant';
const password = process.env.MERCHANT_PASSWORD || '';
const jwtSecret = process.env.JWT_SECRET || 'dev-only-secret';
const expiresIn = process.env.JWT_EXPIRES_IN || '12h';

export function authEnabled() {
  return Boolean(password);
}

function safeEqual(a, b) {
  const ba = Buffer.from(String(a));
  const bb = Buffer.from(String(b));
  return ba.length === bb.length && crypto.timingSafeEqual(ba, bb);
}

/** POST /api/auth/login — exchange merchant credentials for a JWT. */
export function login(req, res) {
  if (!authEnabled()) {
    return res.status(503).json({ error: 'auth_disabled' });
  }
  const { username: u, password: p } = req.body || {};
  if (!safeEqual(u ?? '', username) || !safeEqual(p ?? '', password)) {
    return res.status(401).json({ error: 'invalid_credentials' });
  }
  const token = jwt.sign({ sub: username, role: 'merchant' }, jwtSecret, { expiresIn });
  res.json({ token, tokenType: 'Bearer', expiresIn });
}

/** Merchant Auth Middleware: require a valid Bearer JWT on protected routes. */
export function requireMerchant(req, res, next) {
  if (!authEnabled()) return next(); // dev mode: auth disabled

  const header = req.headers.authorization || '';
  const token = header.startsWith('Bearer ') ? header.slice(7) : null;
  if (!token) {
    return res.status(401).json({ error: 'missing_token' });
  }
  try {
    req.merchant = jwt.verify(token, jwtSecret);
    next();
  } catch {
    res.status(401).json({ error: 'invalid_token' });
  }
}
