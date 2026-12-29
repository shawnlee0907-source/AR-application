import { Router } from 'express';
import multer from 'multer';
import { ObjectId } from 'mongodb';
import { models, putFile, getFileStream, deleteFile } from './db.js';
import { requireMerchant, authEnabled } from './auth.js';
import { pagination, escapeRegex, isNonEmptyString, isOptionalString, isValidPrice, isValidSizeMm } from './helpers.js';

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
// Query: ?q=<search> &page=<n> &limit=<n>  (limit max 100, default 20)
modelsRouter.get('/', async (req, res, next) => {
  try {
    const { page, limit, skip } = pagination(req);
    const q = typeof req.query.q === 'string' ? req.query.q.trim().slice(0, 100) : '';

    const filter = q
      ? { $or: [
          { name: { $regex: escapeRegex(q), $options: 'i' } },
          { description: { $regex: escapeRegex(q), $options: 'i' } },
        ] }
      : {};

    const [docs, total] = await Promise.all([
      models.find(filter).sort({ createdAt: -1 }).skip(skip).limit(limit).toArray(),
      models.countDocuments(filter),
    ]);

    res.json({
      models: docs.map((d) => serialize(d, req)),
      total,
      page,
      limit,
      pages: Math.ceil(total / limit),
    });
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
      if (!isNonEmptyString(req.body.name, 120)) {
        return res.status(400).json({ error: 'missing_or_invalid_name' });
      }
      if (!isOptionalString(req.body.description, 2000)) {
        return res.status(400).json({ error: 'invalid_description' });
      }
      const price = req.body.price === undefined || req.body.price === '' ? null : Number(req.body.price);
      const sizeMm = req.body.sizeMm === undefined || req.body.sizeMm === '' ? null : Number(req.body.sizeMm);
      if (!isValidPrice(price)) {
        return res.status(400).json({ error: 'invalid_price' });
      }
      if (!isValidSizeMm(sizeMm)) {
        return res.status(400).json({ error: 'invalid_sizeMm' });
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
        sizeMm,
        price,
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
    if (req.body.name !== undefined) {
      if (!isNonEmptyString(req.body.name, 120)) {
        return res.status(400).json({ error: 'invalid_name' });
      }
      updates.name = req.body.name.trim();
    }
    if (req.body.description !== undefined) {
      if (!isOptionalString(req.body.description, 2000)) {
        return res.status(400).json({ error: 'invalid_description' });
      }
      updates.description = req.body.description.trim();
    }
    if (req.body.price !== undefined) {
      const price = req.body.price === null ? null : Number(req.body.price);
      if (!isValidPrice(price)) return res.status(400).json({ error: 'invalid_price' });
      updates.price = price;
    }
    if (req.body.sizeMm !== undefined) {
      const sizeMm = req.body.sizeMm === null ? null : Number(req.body.sizeMm);
      if (!isValidSizeMm(sizeMm)) return res.status(400).json({ error: 'invalid_sizeMm' });
      updates.sizeMm = sizeMm;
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
