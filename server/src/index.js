import express from 'express';
import cors from 'cors';
import { connectDb, closeDb } from './db.js';
import { modelsRouter } from './models.js';
import { ordersRouter, cartsRouter } from './orders.js';
import { login, authEnabled } from './auth.js';

const app = express();
const port = Number(process.env.PORT || 3000);

app.use(cors());
app.use(express.json({ limit: '1mb' }));

app.get('/api/health', (req, res) => {
  res.json({ ok: true, auth: authEnabled() ? 'enabled' : 'disabled', time: new Date().toISOString() });
});

app.post('/api/auth/login', login);
app.use('/api/models', modelsRouter);
app.use('/api/orders', ordersRouter);
app.use('/api/cart', cartsRouter);

// multer / GridFS errors -> JSON instead of HTML stack traces
app.use((err, req, res, next) => {
  if (err?.code === 'LIMIT_FILE_SIZE') {
    return res.status(413).json({ error: 'file_too_large' });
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
