import { Router } from 'express';
import multer from 'multer';
import { ObjectId } from 'mongodb';
import { models, putFile, getFileStream, deleteFile } from './db.js';
import { requireMerchant, authEnabled } from './auth.js';

export const modelsRouter = Router();

const ALLOWED_EXTENSIONS = new Set(['glb', 'gltf', 'obj']);
const MAX_FILE_BYTES = 100 * 1024 * 1024; // 100 MB

const upload = multer({
  storage: multer.memoryStorage(),
  limits: { fileSize: MAX_FILE_BYTES, files: 2 },
});

function publicBaseUrl(req) {
  return (process.env.PUBLIC_BASE_URL || `${req.protocol}://${req.get('host')}`).replace(/\/$/, '');
}

function serialize(doc, req) {
  if (!doc) return null;
  const base = publicBaseUrl(req);
  return {
    id: doc._id.toString(),
    name: doc.name,
    description: doc.description || '',
    format: doc.format,
    sizeBytes: doc.sizeBytes,
    sizeMm: doc.sizeMm || null,
    price: doc.price ?? null,
    fileUrl: `${base}/api/models/${doc._id}/file`,
    thumbnailUrl: doc.thumbnailId ? `${base}/api/models/${doc._id}/thumbnail` : null,
    createdAt: doc.createdAt,
  };
}

function parseId(req, res) {
  if (!ObjectId.isValid(req.params.id)) {
    res.status(400).json({ error: 'invalid_id' });
    return null;
  }
  return new ObjectId(req.params.id);
}

// GET /api/models — public catalog listing
modelsRouter.get('/', async (req, res, next) => {
  try {
    const docs = await models.find({}).sort({ createdAt: -1 }).toArray();
    res.json({ models: docs.map((d) => serialize(d, req)) });
  } catch (err) {
    next(err);
  }
});

// GET /api/models/:id — single model metadata
modelsRouter.get('/:id', async (req, res, next) => {
  try {
    const id = parseId(req, res);
    if (!id) return;
    const doc = await models.findOne({ _id: id });
    if (!doc) return res.status(404).json({ error: 'not_found' });
    res.json(serialize(doc, req));
  } catch (err) {
    next(err);
  }
});

// GET /api/models/:id/file — stream the 3D asset from GridFS
modelsRouter.get('/:id/file', async (req, res, next) => {
  try {
    const id = parseId(req, res);
    if (!id) return;
    const doc = await models.findOne({ _id: id });
    if (!doc) return res.status(404).json({ error: 'not_found' });

    res.setHeader('Content-Type', doc.contentType || 'model/gltf-binary');
    res.setHeader('Content-Length', doc.sizeBytes);
    res.setHeader('Content-Disposition', `inline; filename="${doc.originalName}"`);
    getFileStream(doc.fileId).on('error', next).pipe(res);
  } catch (err) {
    next(err);
  }
});

// GET /api/models/:id/thumbnail — stream the thumbnail image from GridFS
modelsRouter.get('/:id/thumbnail', async (req, res, next) => {
  try {
    const id = parseId(req, res);
    if (!id) return;
    const doc = await models.findOne({ _id: id });
    if (!doc?.thumbnailId) return res.status(404).json({ error: 'not_found' });

    res.setHeader('Content-Type', doc.thumbnailContentType || 'image/jpeg');
    getFileStream(doc.thumbnailId).on('error', next).pipe(res);
  } catch (err) {
    next(err);
  }
});

// POST /api/models — multipart upload (merchant)
// fields: file (required), thumbnail (optional image), name, description,
//         format, price, sizeMm
modelsRouter.post(
  '/',
  requireMerchant,
  upload.fields([
    { name: 'file', maxCount: 1 },
    { name: 'thumbnail', maxCount: 1 },
  ]),
  async (req, res, next) => {
    try {
      const file = req.files?.file?.[0];
      if (!file) return res.status(400).json({ error: 'missing_file' });

      const originalName = file.originalname || 'model.glb';
      const ext = originalName.split('.').pop()?.toLowerCase() || '';
      const format = (req.body.format || ext).toLowerCase();
      if (!ALLOWED_EXTENSIONS.has(format)) {
        return res.status(415).json({ error: 'unsupported_format', allowed: [...ALLOWED_EXTENSIONS] });
      }
      if (!req.body.name?.trim()) {
        return res.status(400).json({ error: 'missing_name' });
      }

      const thumb = req.files?.thumbnail?.[0];
      const [fileId, thumbnailId] = await Promise.all([
        putFile(file.buffer, originalName, file.mimetype || 'model/gltf-binary'),
        thumb ? putFile(thumb.buffer, thumb.originalname, thumb.mimetype || 'image/jpeg') : null,
      ]);

      const doc = {
        name: req.body.name.trim(),
        description: (req.body.description || '').trim(),
        format,
        originalName,
        contentType: file.mimetype || 'model/gltf-binary',
        sizeBytes: file.size,
        sizeMm: req.body.sizeMm ? Number(req.body.sizeMm) : null,
        price: req.body.price !== undefined && req.body.price !== '' ? Number(req.body.price) : null,
        fileId,
        thumbnailId: thumbnailId ?? null,
        thumbnailContentType: thumb?.mimetype || null,
        createdAt: new Date(),
      };

      const result = await models.insertOne(doc);
      res.status(201).json(serialize({ ...doc, _id: result.insertedId }, req));
    } catch (err) {
      next(err);
    }
  }
);

// PATCH /api/models/:id — update metadata (merchant)
modelsRouter.patch('/:id', requireMerchant, async (req, res, next) => {
  try {
    const id = parseId(req, res);
    if (!id) return;

    const updates = {};
    for (const key of ['name', 'description', 'sizeMm', 'price']) {
      if (req.body[key] !== undefined) updates[key] = req.body[key];
    }
    if (!Object.keys(updates).length) {
      return res.status(400).json({ error: 'nothing_to_update' });
    }

    const result = await models.findOneAndUpdate(
      { _id: id },
      { $set: updates },
      { returnDocument: 'after' }
    );
    if (!result) return res.status(404).json({ error: 'not_found' });
    res.json(serialize(result, req));
  } catch (err) {
    next(err);
  }
});

// DELETE /api/models/:id — remove metadata + GridFS files (merchant)
modelsRouter.delete('/:id', requireMerchant, async (req, res, next) => {
  try {
    const id = parseId(req, res);
    if (!id) return;

    const doc = await models.findOneAndDelete({ _id: id });
    if (!doc) return res.status(404).json({ error: 'not_found' });

    await Promise.all([
      deleteFile(doc.fileId),
      doc.thumbnailId ? deleteFile(doc.thumbnailId) : null,
    ]);
    res.json({ deleted: true, id: id.toString() });
  } catch (err) {
    next(err);
  }
});

export { authEnabled };
