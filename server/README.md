# AR Model Server

Backend API for the AR model placement app (Chapter 3): product & 3D asset
catalog, order & checkout processing, cart sync, and merchant auth.

## Stack

- **Node.js + Express.js** — REST API
- **MongoDB** — `models` (catalog metadata), `orders`, `carts` collections;
  **GridFS** (`model_files` bucket) stores 3D binaries and thumbnails
- **JWT** — Merchant Auth Middleware for catalog/order mutations

## Setup

```bash
npm install
cp .env.example .env
# edit .env: MONGODB_URI (local mongod or Atlas), PUBLIC_BASE_URL = http://<LAN-IP>:3000
npm start
```

Health check: `GET /api/health`

### Merchant auth

Set `MERCHANT_PASSWORD` (and optionally `MERCHANT_USERNAME`, `JWT_SECRET`) in
`.env`. Then:

```bash
curl -X POST /api/auth/login -H 'Content-Type: application/json' \
  -d '{"username":"merchant","password":"<your-password>"}'
# -> { "token": "..." }
```

Send `Authorization: Bearer <token>` on `POST/PATCH/DELETE /api/models` and
`GET/PATCH /api/orders`. Leave `MERCHANT_PASSWORD` empty to disable auth
(local development only).

## Endpoints

| Method | Path | Auth | Description |
| --- | --- | --- | --- |
| GET | `/api/health` | — | Health check |
| POST | `/api/auth/login` | — | Merchant login -> JWT |
| GET | `/api/models` | — | List catalog. Query: `?q=<search>`, `?page=`, `?limit=` (max 100). Returns `{models, total, page, limit, pages}` |
| GET | `/api/models/:id` | — | Model metadata |
| GET | `/api/models/:id/file` | — | Stream 3D asset (GridFS) |
| GET | `/api/models/:id/thumbnail` | — | Stream thumbnail |
| POST | `/api/models` | merchant | Multipart upload: `file`, `thumbnail?`, `name`, `description`, `format`, `price`, `sizeMm` |
| PATCH | `/api/models/:id` | merchant | Update metadata |
| DELETE | `/api/models/:id` | merchant | Delete model + files |
| POST | `/api/cart/sync` | — | Cart sync: `{ clientId, items: [{modelId, quantity}] }` |
| GET | `/api/cart/:clientId` | — | Fetch synced cart |
| POST | `/api/orders` | — | Checkout: `{ customer: {name, phone, email?, address?}, items: [{modelId, quantity}], paymentMethod? }` |
| GET | `/api/orders` | merchant | List orders. Query: `?status=`, `?page=`, `?limit=` |
| GET | `/api/orders/:id` | — | Order status lookup |
| PATCH | `/api/orders/:id` | merchant | Update status: `pending, paid, processing, shipped, delivered, cancelled` |

Model response shape (what the Android app consumes):

```json
{
  "id": "...",
  "name": "Office chair",
  "description": "...",
  "format": "glb",
  "sizeBytes": 12345,
  "sizeMm": null,
  "price": null,
  "fileUrl": "http://<host>/api/models/<id>/file",
  "thumbnailUrl": "http://<host>/api/models/<id>/thumbnail",
  "createdAt": "..."
}
```

Order totals are computed server-side from `price` in the catalog, so the
client cannot tamper with amounts.

## Seeding

```bash
node make-sample.mjs                  # writes samples/cube.glb (1m cube)
node seed.mjs samples/cube.glb "Test cube" http://127.0.0.1:3000
```

With auth enabled, set `MERCHANT_USERNAME` / `MERCHANT_PASSWORD` env vars so
`seed.mjs` can log in first.

## Notes

- Accepted model formats: `.glb`, `.gltf`, `.obj` (max 100 MB).
- `PUBLIC_BASE_URL` must be reachable from the phone — use the LAN IP, not
  `localhost`.
- `ALLOWED_ORIGINS` restricts browser CORS origins (comma-separated). Empty
  allows any origin — fine for dev, set it in production.
- Rate limits: 20 login attempts / 15 min per IP, 600 req / 15 min per IP on
  `/api/*`. helmet security headers are enabled; model files are served with
  `Cross-Origin-Resource-Policy: cross-origin` so the CMS/app can embed them.
