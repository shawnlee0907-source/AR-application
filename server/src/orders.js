import { Router } from 'express';
import { ObjectId } from 'mongodb';
import { db, models, orders } from './db.js';
import { requireMerchant } from './auth.js';
import { pagination, isNonEmptyString, isOptionalString } from './helpers.js';

export const ordersRouter = Router();
export const cartsRouter = Router();

const carts = () => db.collection('carts');

const ORDER_STATUSES = ['pending', 'paid', 'processing', 'shipped', 'delivered', 'cancelled'];
const PAYMENT_METHODS = ['cod', 'card'];
const MAX_ITEMS = 100;
const MAX_QTY = 99;
const EMAIL_RE = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;

function orderNumber() {
  const d = new Date();
  const ymd = `${d.getFullYear()}${String(d.getMonth() + 1).padStart(2, '0')}${String(d.getDate()).padStart(2, '0')}`;
  const rand = Math.random().toString(36).slice(2, 8).toUpperCase();
  return `AR-${ymd}-${rand}`;
}

function serializeOrder(doc) {
  if (!doc) return null;
  return {
    id: doc._id.toString(),
    orderNumber: doc.orderNumber,
    status: doc.status,
    customer: doc.customer,
    items: doc.items,
    total: doc.total,
    currency: doc.currency || 'USD',
    createdAt: doc.createdAt,
    updatedAt: doc.updatedAt,
  };
}

function serializeCart(doc) {
  if (!doc) return { clientId: null, items: [] };
  return { clientId: doc.clientId ?? doc._id?.toString(), items: doc.items || [], updatedAt: doc.updatedAt };
}

// ---------- Cart sync ----------

// POST /api/cart/sync — upsert the client's cart { clientId, items: [{modelId, quantity}] }
cartsRouter.post('/sync', async (req, res, next) => {
  try {
    const { clientId, items } = req.body || {};
    if (typeof clientId !== 'string' || !clientId.trim()) {
      return res.status(400).json({ error: 'missing_client_id' });
    }
    if (!Array.isArray(items) || items.length > MAX_ITEMS) {
      return res.status(400).json({ error: 'invalid_items' });
    }

    const clean = items
      .filter((i) => ObjectId.isValid(i.modelId) && Number.isInteger(i.quantity) && i.quantity > 0 && i.quantity <= MAX_QTY)
      .map((i) => ({ modelId: i.modelId, quantity: i.quantity }));

    const id = ObjectId.isValid(clientId) ? new ObjectId(clientId) : null;
    const filter = id ? { _id: id } : { clientId: clientId.trim() };
    const saved = await carts().findOneAndUpdate(
      filter,
      {
        $set: {
          clientId: clientId.trim(),
          items: clean,
          updatedAt: new Date(),
        },
        $setOnInsert: id ? {} : { _id: new ObjectId() },
      },
      { upsert: true, returnDocument: 'after' }
    );
    res.json(serializeCart(saved));
  } catch (err) {
    next(err);
  }
});

// GET /api/cart/:clientId — fetch a synced cart
cartsRouter.get('/:clientId', async (req, res, next) => {
  try {
    const doc = await carts().findOne({ clientId: req.params.clientId });
    res.json(serializeCart(doc ?? { clientId: req.params.clientId, items: [] }));
  } catch (err) {
    next(err);
  }
});

// ---------- Checkout / orders ----------

// POST /api/orders — checkout: { customer, items: [{modelId, quantity}], paymentMethod? }
ordersRouter.post('/', async (req, res, next) => {
  try {
    const { customer = {}, items, paymentMethod = 'cod' } = req.body || {};

    if (!isNonEmptyString(customer.name, 120) || !isNonEmptyString(customer.phone, 40)) {
      return res.status(400).json({ error: 'missing_or_invalid_customer_info', required: ['name', 'phone'] });
    }
    if (!isOptionalString(customer.email, 200) || (customer.email && !EMAIL_RE.test(customer.email.trim()))) {
      return res.status(400).json({ error: 'invalid_email' });
    }
    if (!isOptionalString(customer.address, 500)) {
      return res.status(400).json({ error: 'invalid_address' });
    }
    if (!PAYMENT_METHODS.includes(paymentMethod)) {
      return res.status(400).json({ error: 'invalid_payment_method', allowed: PAYMENT_METHODS });
    }
    if (!Array.isArray(items) || items.length === 0 || items.length > MAX_ITEMS) {
      return res.status(400).json({ error: 'invalid_items' });
    }

    // Validate every line against the catalog and price the order server-side.
    const orderItems = [];
    let total = 0;
    for (const item of items) {
      if (!ObjectId.isValid(item.modelId) || !Number.isInteger(item.quantity) || item.quantity < 1 || item.quantity > MAX_QTY) {
        return res.status(400).json({ error: 'invalid_item', modelId: item.modelId });
      }
      const model = await models.findOne({ _id: new ObjectId(item.modelId) });
      if (!model) {
        return res.status(404).json({ error: 'model_not_found', modelId: item.modelId });
      }
      const unitPrice = model.price ?? 0;
      const lineTotal = unitPrice * item.quantity;
      total += lineTotal;
      orderItems.push({
        modelId: model._id.toString(),
        name: model.name,
        quantity: item.quantity,
        unitPrice,
        lineTotal,
      });
    }

    const doc = {
      orderNumber: orderNumber(),
      status: 'pending',
      customer: {
        name: customer.name.trim(),
        phone: customer.phone.trim(),
        email: customer.email?.trim() || null,
        address: customer.address?.trim() || null,
      },
      items: orderItems,
      total,
      currency: 'USD',
      paymentMethod,
      createdAt: new Date(),
      updatedAt: new Date(),
    };

    const result = await orders.insertOne(doc);
    res.status(201).json(serializeOrder({ ...doc, _id: result.insertedId }));
  } catch (err) {
    next(err);
  }
});

// GET /api/orders — merchant order list (newest first)
// Query: ?status=<status> &page=<n> &limit=<n>
ordersRouter.get('/', requireMerchant, async (req, res, next) => {
  try {
    const { page, limit, skip } = pagination(req);
    const filter = req.query.status && ORDER_STATUSES.includes(req.query.status)
      ? { status: req.query.status }
      : {};
    const [docs, total] = await Promise.all([
      orders.find(filter).sort({ createdAt: -1 }).skip(skip).limit(limit).toArray(),
      orders.countDocuments(filter),
    ]);
    res.json({
      orders: docs.map(serializeOrder),
      total,
      page,
      limit,
      pages: Math.ceil(total / limit),
    });
  } catch (err) {
    next(err);
  }
});

// GET /api/orders/:id — order status lookup
ordersRouter.get('/:id', async (req, res, next) => {
  try {
    if (!ObjectId.isValid(req.params.id)) {
      return res.status(400).json({ error: 'invalid_id' });
    }
    const doc = await orders.findOne({ _id: new ObjectId(req.params.id) });
    if (!doc) return res.status(404).json({ error: 'not_found' });
    res.json(serializeOrder(doc));
  } catch (err) {
    next(err);
  }
});

// PATCH /api/orders/:id — merchant updates order status
ordersRouter.patch('/:id', requireMerchant, async (req, res, next) => {
  try {
    if (!ObjectId.isValid(req.params.id)) {
      return res.status(400).json({ error: 'invalid_id' });
    }
    const { status } = req.body || {};
    if (!ORDER_STATUSES.includes(status)) {
      return res.status(400).json({ error: 'invalid_status', allowed: ORDER_STATUSES });
    }

    const doc = await orders.findOneAndUpdate(
      { _id: new ObjectId(req.params.id) },
      { $set: { status, updatedAt: new Date() } },
      { returnDocument: 'after' }
    );
    if (!doc) return res.status(404).json({ error: 'not_found' });
    res.json(serializeOrder(doc));
  } catch (err) {
    next(err);
  }
});
