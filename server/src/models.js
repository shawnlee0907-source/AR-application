const express = require('express');
const multer = require('multer');
const { Readable } = require('stream');
const { ObjectId } = require('mongodb');
const { getStore } = require('./db');

const router = express.Router();

const MAX_MODEL_BYTES = Number(process.env.MAX_MODEL_BYTES || 104857600);
const MODEL_EXTENSIONS = new Set(['.glb', '.gltf', '.obj']);
const THUMBNAIL_MIME = new Set(['image/png', 'image/jpeg', 'image/webp']);

const upload = multer({
  storage: multer.memoryStorage(),
  limits: {
    fileSize: MAX_MODEL_BYTES,
    files: 2,
    fields: 8
  }
});

function baseUrl(req) {
  const configured = (process.env.PUBLIC_BASE_URL || '').trim().replace(/\/+$/, '');
  return configured || `${req.protocol}://${req.get('host')}`;
}

function toDto(doc, req) {
  const root = baseUrl(req);
  return {
    id: String(doc._id),
    name: doc.name,
    description: doc.description || '',
    fileName: doc.fileName,
    contentType: doc.contentType,
    size: doc.size,
    hasThumbnail: Boolean(doc.thumbnailId),
    fileUrl: `${root}/api/models/${doc._id}/file`,
    thumbnailUrl: doc.thumbnailId ? `${root}/api/models/${doc._id}/thumbnail` : null,
    createdAt: doc.createdAt,
    updatedAt: doc.updatedAt
  };
}

function validId(id) {
  return ObjectId.isValid(id) && String(new ObjectId(id)) === id;
}

function extensionOf(name) {
  const dot = name.lastIndexOf('.');
  return dot < 0 ? '' : name.slice(dot).toLowerCase();
}

function parseRange(header, size) {
  if (!header) return null;
  const match = /^bytes=(\d*)-(\d*)$/.exec(header.trim());
  if (!match) return null;
  let start;
  let end;
  if (match[1] === '' && match[2] === '') return null;
  if (match[1] === '') {
    const suffix = Number(match[2]);
    if (!Number.isFinite(suffix) || suffix <= 0) return null;
    start = Math.max(0, size - suffix);
    end = size - 1;
  } else {
    start = Number(match[1]);
    end = match[2] === '' ? size - 1 : Number(match[2]);
  }
  if (!Number.isInteger(start) || !Number.isInteger(end) || start < 0 || end < start || start >= size) {
    return null;
  }
  return { start, end: Math.min(end, size - 1) };
}

function sendGridFile(req, res, fileId, doc) {
  const { bucket } = getStore();
  const range = parseRange(req.headers.range, doc.size);

  if (range) {
    res.status(206);
    res.setHeader('Content-Range', `bytes ${range.start}-${range.end}/${doc.size}`);
    res.setHeader('Accept-Ranges', 'bytes');
    res.setHeader('Content-Length', range.end - range.start + 1);
  } else {
    res.setHeader('Accept-Ranges', 'bytes');
    res.setHeader('Content-Length', doc.size);
  }
  res.setHeader('Content-Type', doc.contentType || 'application/octet-stream');
  res.setHeader('Content-Disposition', `inline; filename="${doc.fileName.replace(/"/g, '')}"`);

  const stream = range
    ? bucket.openDownloadStream(fileId, { start: range.start, end: range.end })
    : bucket.openDownloadStream(fileId);

  stream.on('error', (err) => {
    if (!res.headersSent) res.status(500).json({ error: 'Failed to read file', detail: err.message });
    else res.destroy(err);
  });
  stream.pipe(res);
}

router.get('/', async (req, res, next) => {
  try {
    const { models } = getStore();
    const docs = await models.find({}).sort({ createdAt: -1 }).toArray();
    res.json(docs.map((doc) => toDto(doc, req)));
  } catch (err) {
    next(err);
  }
});

router.get('/:id', async (req, res, next) => {
  try {
    if (!validId(req.params.id)) return res.status(400).json({ error: 'Invalid model id' });
    const { models } = getStore();
    const doc = await models.findOne({ _id: new ObjectId(req.params.id) });
    if (!doc) return res.status(404).json({ error: 'Model not found' });
    res.json(toDto(doc, req));
  } catch (err) {
    next(err);
  }
});

router.get('/:id/file', async (req, res, next) => {
  try {
    if (!validId(req.params.id)) return res.status(400).json({ error: 'Invalid model id' });
    const { models } = getStore();
    const doc = await models.findOne({ _id: new ObjectId(req.params.id) });
    if (!doc) return res.status(404).json({ error: 'Model not found' });
    sendGridFile(req, res, doc.fileId, doc);
  } catch (err) {
    next(err);
  }
});

router.get('/:id/thumbnail', async (req, res, next) => {
  try {
    if (!validId(req.params.id)) return res.status(400).json({ error: 'Invalid model id' });
    const { models } = getStore();
    const doc = await models.findOne({ _id: new ObjectId(req.params.id) });
    if (!doc) return res.status(404).json({ error: 'Model not found' });
    if (!doc.thumbnailId) return res.status(404).json({ error: 'This model has no thumbnail' });
    sendGridFile(req, res, doc.thumbnailId, {
      fileName: `${doc.name}-thumbnail`,
      contentType: doc.thumbnailContentType || 'image/jpeg',
      size: doc.thumbnailSize || 0
    });
  } catch (err) {
    next(err);
  }
});

router.post('/', upload.fields([
  { name: 'model', maxCount: 1 },
  { name: 'thumbnail', maxCount: 1 }
]), async (req, res, next) => {
  const { bucket, models } = getStore();
  const modelFile = req.files && req.files.model && req.files.model[0];
  const thumbnailFile = req.files && req.files.thumbnail && req.files.thumbnail[0];
  const createdFileIds = [];

  try {
    if (!modelFile) return res.status(400).json({ error: 'A model file is required (field: model)' });

    const ext = extensionOf(modelFile.originalname);
    if (!MODEL_EXTENSIONS.has(ext)) {
      return res.status(400).json({ error: `Unsupported model type ${ext || '(none)'}. Use .glb, .gltf or .obj` });
    }

    const name = String(req.body.name || '').trim();
    if (!name) return res.status(400).json({ error: 'A model name is required' });
    if (name.length > 120) return res.status(400).json({ error: 'Name is too long (max 120 characters)' });

    if (thumbnailFile && !THUMBNAIL_MIME.has(thumbnailFile.mimetype)) {
      return res.status(400).json({ error: 'Thumbnail must be a PNG, JPEG or WebP image' });
    }

    const now = new Date();
    const modelUpload = await bucket.uploadFromStream(
      modelFile.originalname,
      Readable.from(modelFile.buffer),
      { contentType: modelFile.mimetype || 'application/octet-stream' }
    );
    createdFileIds.push(modelUpload._id);

    let thumbnailUpload;
    if (thumbnailFile) {
      thumbnailUpload = await bucket.uploadFromStream(
        thumbnailFile.originalname,
        Readable.from(thumbnailFile.buffer),
        { contentType: thumbnailFile.mimetype }
      );
      createdFileIds.push(thumbnailUpload._id);
    }

    const doc = {
      name,
      description: String(req.body.description || '').trim().slice(0, 1000),
      fileName: modelFile.originalname,
      contentType: modelFile.mimetype || 'application/octet-stream',
      size: modelFile.size,
      fileId: modelUpload._id,
      thumbnailId: thumbnailUpload ? thumbnailUpload._id : null,
      thumbnailContentType: thumbnailFile ? thumbnailFile.mimetype : null,
      thumbnailSize: thumbnailFile ? thumbnailFile.size : null,
      createdAt: now,
      updatedAt: now
    };

    const result = await models.insertOne(doc);
    res.status(201).json(toDto({ ...doc, _id: result.insertedId }, req));
  } catch (err) {
    await Promise.all(createdFileIds.map((id) => bucket.delete(id).catch(() => {})));
    next(err);
  }
});

router.delete('/:id', async (req, res, next) => {
  const { bucket, models } = getStore();
  try {
    if (!validId(req.params.id)) return res.status(400).json({ error: 'Invalid model id' });
    const objectId = new ObjectId(req.params.id);
    const doc = await models.findOne({ _id: objectId });
    if (!doc) return res.status(404).json({ error: 'Model not found' });

    await models.deleteOne({ _id: objectId });
    await bucket.delete(doc.fileId).catch(() => {});
    if (doc.thumbnailId) await bucket.delete(doc.thumbnailId).catch(() => {});
    res.status(204).end();
  } catch (err) {
    next(err);
  }
});

module.exports = router;
