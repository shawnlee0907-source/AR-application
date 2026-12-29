// Start the API with an in-memory MongoDB (no local mongod / Atlas needed).
// Data is lost on restart — for development and testing only.
import { MongoMemoryServer } from 'mongodb-memory-server';

const mongod = await MongoMemoryServer.create();
process.env.MONGODB_URI = mongod.getUri();
console.log(`In-memory MongoDB: ${mongod.getUri()}`);

await import('./src/index.js');
