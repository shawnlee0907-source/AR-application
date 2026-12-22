const { MongoClient, GridFSBucket } = require('mongodb');

const uri = process.env.MONGODB_URI || 'mongodb://127.0.0.1:27017';
const dbName = process.env.MONGODB_DB || 'ar_model_catalog';

let client;
let db;
let bucket;
let models;

async function connect() {
  if (db) return { db, bucket, models };

  client = new MongoClient(uri);
  await client.connect();

  db = client.db(dbName);
  bucket = new GridFSBucket(db, { bucketName: 'model_files' });
  models = db.collection('models');

  await models.createIndex({ createdAt: -1 });

  return { db, bucket, models };
}

function getStore() {
  if (!db) throw new Error('Database is not connected');
  return { db, bucket, models };
}

async function close() {
  if (client) await client.close();
  client = undefined;
  db = undefined;
  bucket = undefined;
  models = undefined;
}

module.exports = { connect, close, getStore };
