import express from 'express';
import cors from 'cors';
import helmet from 'helmet';
import morgan from 'morgan';
import rateLimit from 'express-rate-limit';
import { connectDb, closeDb } from './db.js';
import { modelsRouter } from './models.js';
import { ordersRouter, cartsRouter } from './orders.js';
import { login, authEnabled } from './auth.js';

const app = express();
const port = Number(process.env.PORT || 3000);

// Comma-separated list of allowed origins; empty = reflect any (dev default).
const allowedOrigins = (process.env.ALLOWED_ORIGINS || '')
  .split(',')
  .map((s) => s.trim())
  .filter(Boolean);

app.set('trust proxy', 1); // correct client IPs when behind a reverse proxy
app.use(helmet({
  // Model files/thumbnails are embedded cross-origin (CMS <img>, Android app)
  crossOriginResourcePolicy: { policy: 'cross-origin' },
}));
app.use(morgan(process.env.NODE_ENV === 'production' ? 'combined' : 'dev'));
app.use(cors({
  origin: allowedOrigins.length ? allowedOrigins : true,
}));
app.use(express.json({ limit: '1mb' }));

// Rate limits: strict on login, looser on the rest of the API.
const loginLimiter = rateLimit({
  windowMs: 15 * 60 * 1000,
  limit: 20,
  standardHeaders: 'draft-7',
  legacyHeaders: false,
  message: { error: 'too_many_requests' },
});
const apiLimiter = rateLimit({
  windowMs: 15 * 60 * 1000,
  limit: 600,
  standardHeaders: 'draft-7',
  legacyHeaders: false,
  message: { error: 'too_many_requests' },
});

app.use('/api', apiLimiter);

app.get('/api/health', (req, res) => {
  res.json({ ok: true, auth: authEnabled() ? 'enabled' : 'disabled', time: new Date().toISOString() });
});

app.post('/api/auth/login', loginLimiter, login);
app.use('/api/models', modelsRouter);
app.use('/api/orders', ordersRouter);
app.use('/api/cart', cartsRouter);

// Unknown API routes -> JSON 404 (not Express's HTML page)
app.use('/api', (req, res) => {
  res.status(404).json({ error: 'not_found', path: req.path });
});

// multer / GridFS errors -> JSON instead of HTML stack traces
app.use((err, req, res, next) => {
  if (err?.code === 'LIMIT_FILE_SIZE') {
    return res.status(413).json({ error: 'file_too_large' });
  }
  if (err?.type === 'entity.too.large') {
    return res.status(413).json({ error: 'payload_too_large' });
  }
  console.error(err);
  res.status(err.status || 500).json({ error: err.message || 'internal_error' });
});

try {
  await connectDb();
} catch (err) {
  console.error(`Failed to connect to MongoDB at ${process.env.MONGODB_URI || 'mongodb://127.0.0.1:27017'}`);
  console.error('Start mongod locally or set MONGODB_URI to an Atlas connection string.');
  console.error(err.message);
  process.exit(1);
}

const server = app.listen(port, () => {
  console.log(`API listening on http://0.0.0.0:${port}`);
  console.log(`Public base URL: ${process.env.PUBLIC_BASE_URL || `http://localhost:${port}`}`);
});

for (const sig of ['SIGINT', 'SIGTERM']) {
  process.on(sig, async () => {
    server.close();
    await closeDb();
    process.exit(0);
  });
}
