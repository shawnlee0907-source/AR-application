require('dotenv').config();

const express = require('express');
const cors = require('cors');
const { connect, close } = require('./db');
const modelsRouter = require('./models');

const app = express();
const port = Number(process.env.PORT || 3000);

app.use(cors());
app.use(express.json());

app.get('/api/health', (req, res) => {
  res.json({ status: 'ok' });
});

app.use('/api/models', modelsRouter);

app.use((err, req, res, next) => {
  console.error(err);
  if (err.code === 'LIMIT_FILE_SIZE') {
    return res.status(413).json({ error: 'File is too large' });
  }
  res.status(500).json({ error: 'Server error', detail: err.message });
});

async function main() {
  try {
    await connect();
    app.listen(port, () => {
      console.log(`AR model API listening on http://0.0.0.0:${port}`);
    });
  } catch (err) {
    console.error('Failed to start API:', err);
    process.exit(1);
  }
}

for (const signal of ['SIGINT', 'SIGTERM']) {
  process.on(signal, async () => {
    await close();
    process.exit(0);
  });
}

main();
