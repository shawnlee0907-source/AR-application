import 'dotenv/config';
import { MongoClient, GridFSBucket } from 'mongodb';

const uri = process.env.MONGODB_URI || 'mongodb://127.0.0.1:27017';
const dbName = process.env.MONGODB_DB || 'ar_catalog';

export const client = new MongoClient(uri, {
  serverSelectionTimeoutMS: 5000,
});

export let db;
export let models;   // product metadata collection
export let orders;   // order & checkout collection
export let bucket;   // GridFS bucket for 3D assets + thumbnails

export async function connectDb() {
  await client.connect();
  db = client.db(dbName);
  models = db.collection('models');
  orders = db.collection('orders');
  bucket = new GridFSBucket(db, { bucketName: 'model_files' });

  await models.createIndex({ createdAt: -1 });
  await orders.createIndex({ createdAt: -1 });
  await orders.createIndex({ orderNumber: 1 }, { unique: true });

  console.log(`MongoDB connected: ${uri} / ${dbName}`);
}

export async function closeDb() {
  await client.close();
}

/** Store a buffer in GridFS, return the file ObjectId. */
export function putFile(buffer, filename, contentType) {
  return new Promise((resolve, reject) => {
    const upload = bucket.openUploadStream(filename, {
      contentType,
      metadata: { filename },
    });
    upload.on('error', reject);
    upload.on('finish', () => resolve(upload.id));
    upload.end(buffer);
  });
}

/** Open a GridFS file as a readable stream. */
export function getFileStream(fileId) {
  return bucket.openDownloadStream(fileId);
}

export async function deleteFile(fileId) {
  try {
    await bucket.delete(fileId);
  } catch {
    // file already gone; ignore
  }
}
