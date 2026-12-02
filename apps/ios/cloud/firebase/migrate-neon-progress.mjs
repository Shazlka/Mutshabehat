import { createHash } from 'node:crypto';
import { createReadStream } from 'node:fs';
import { createInterface } from 'node:readline';
import { pathToFileURL } from 'node:url';

const PROJECT = 'qiraat-mobile-sync';
const CHUNK_BYTES = 512 * 1024;
const MAX_BYTES = 32 * CHUNK_BYTES;
const MAX_REVISION = 2147483647;
const TABLES = {
  khatma: {
    khatmas: 6, khatma_read_ayahs: 5, reading_days: 5, reading_days_legacy: 5,
    reading_activity_events: 6, reading_deletions: 6,
  },
  memorization: {
    memorization_ayahs: 14, memorization_batches: 11, memorization_events: 11,
    memorization_goals: 2, memorization_meta: 2,
  },
};

const plainObject = value => value !== null && typeof value === 'object' && !Array.isArray(value);
const exactKeys = (value, keys) => plainObject(value)
  && Object.keys(value).length === keys.length && keys.every(key => Object.hasOwn(value, key));
const digest = bytes => createHash('sha256').update(bytes).digest('hex');
const chunkName = index => String(index).padStart(2, '0');

export function prepare(row) {
  if (!exactKeys(row, ['account_id', 'dataset', 'revision', 'snapshot'])
      || typeof row.account_id !== 'string' || !row.account_id
      || typeof row.dataset !== 'string' || !Object.hasOwn(TABLES, row.dataset)
      || !Number.isInteger(row.revision) || row.revision < 1 || row.revision > MAX_REVISION) {
    throw new Error('Invalid Neon progress row');
  }
  const spec = TABLES[row.dataset];
  if (!exactKeys(row.snapshot, Object.keys(spec))) throw new Error('Unexpected snapshot tables');
  for (const [table, columns] of Object.entries(spec)) {
    const rows = row.snapshot[table];
    if (!Array.isArray(rows) || !rows.every(fields =>
      Array.isArray(fields) && fields.length === columns
      && (table !== 'memorization_meta' || ['milestones_seen', 'quran_completed_at'].includes(fields[0]))
      && fields.every(value => value === null
        || (typeof value === 'string' && value.length <= 256 * 1024 && !value.includes('\0'))))) {
      throw new Error('Invalid snapshot rows in ' + table);
    }
  }
  const orderedSnapshot = Object.fromEntries(Object.keys(spec).map(table => [table, row.snapshot[table]]));
  const bytes = Buffer.from(JSON.stringify(orderedSnapshot));
  if (bytes.length > MAX_BYTES) throw new Error('Snapshot exceeds 16 MiB');
  const chunks = [];
  for (let offset = 0; offset < bytes.length; offset += CHUNK_BYTES) {
    chunks.push(bytes.subarray(offset, offset + CHUNK_BYTES));
  }
  const sha256 = digest(bytes);
  const uploadId = digest('neon-import-v1:' + row.dataset + ':' + row.revision + ':' + sha256).slice(0, 32);
  return {
    chunks,
    manifest: {
      schemaVersion: 1, dataset: row.dataset, revision: row.revision, uploadId,
      chunkCount: chunks.length, byteCount: bytes.length, sha256,
    },
  };
}

function pointsAt(snapshot, manifest) {
  if (!snapshot.exists) return false;
  const current = snapshot.data();
  return current.schemaVersion === manifest.schemaVersion
    && current.dataset === manifest.dataset && current.revision === manifest.revision
    && /^[a-f0-9]{32}$/.test(current.uploadId)
    && current.sha256 === manifest.sha256 && current.byteCount === manifest.byteCount
    && current.chunkCount === manifest.chunkCount;
}

const chunkRef = (ref, uploadId, index) => ref.collection('uploads').doc(uploadId)
  .collection('chunks').doc(chunkName(index));

async function verify(db, ref, expected, manifest) {
  const refs = Array.from({ length: manifest.chunkCount }, (_, index) => chunkRef(ref, manifest.uploadId, index));
  const documents = await db.getAll(...refs);
  const bytes = documents.map((document, index) => {
    const payload = document.data()?.payload;
    if (!Buffer.isBuffer(payload) || !payload.equals(expected.chunks[index])) {
      throw new Error('Firestore chunk differs from the source');
    }
    return payload;
  });
  const restored = Buffer.concat(bytes);
  if (restored.length !== manifest.byteCount || digest(restored) !== manifest.sha256) {
    throw new Error('Firestore snapshot failed the byte count or digest check');
  }
}

export async function importDataset(db, uid, expected) {
  const { manifest, chunks } = expected;
  const ref = db.collection('users').doc(uid).collection('progress').doc(manifest.dataset);
  const previous = await ref.get();
  if (previous.exists) {
    if (!pointsAt(previous, manifest)) throw new Error('Firestore already has different progress');
    await verify(db, ref, expected, previous.data());
    return 'already imported';
  }

  // Stage immutable chunks. A retry reuses the same upload and verifies every stored byte.
  for (const [index, payload] of chunks.entries()) {
    try {
      await chunkRef(ref, manifest.uploadId, index).create({ payload });
    } catch (error) {
      if (error.code !== 6 && error.code !== 'ALREADY_EXISTS') throw error;
    }
  }
  await verify(db, ref, expected, manifest);

  // Publish only if a competing import or a native client has not populated this dataset.
  await db.runTransaction(async transaction => {
    const live = await transaction.get(ref);
    if (live.exists) {
      if (!pointsAt(live, manifest)) throw new Error('Firestore progress changed during import');
      return;
    }
    transaction.create(ref, manifest);
  });
  const published = await ref.get();
  if (!pointsAt(published, manifest)) throw new Error('Firestore manifest differs from the source');
  await verify(db, ref, expected, published.data());
  return 'verified';
}

async function* progressLines(filename) {
  const input = createReadStream(filename, { encoding: 'utf8' });
  const lines = createInterface({ input, crlfDelay: Infinity });
  try {
    for await (const line of lines) if (line.trim()) yield JSON.parse(line);
  } finally {
    lines.close();
    input.destroy();
  }
}

async function run() {
  const [, , mode, file, extra] = process.argv;
  if (!['--dry-run', '--apply'].includes(mode) || !file || extra) {
    throw new Error('Usage: node migrate-neon-progress.mjs --dry-run|--apply progress.ndjson');
  }
  const uid = process.env.QIRAAT_FIREBASE_UID;
  const sourceAccount = process.env.QIRAAT_NEON_ACCOUNT_ID;
  if (!sourceAccount || !uid || uid.length > 128 || uid.includes('/') || /^(__.*__|\.{1,2})$/.test(uid)) {
    throw new Error('Set an independently verified Neon account ID and Firebase UID');
  }

  // Validate the complete input before any live write. File contains at most two datasets for one user.
  const prepared = new Map();
  for await (const row of progressLines(file)) {
    const expected = prepare(row);
    if (row.account_id !== sourceAccount) throw new Error('Export includes a different Neon account');
    if (prepared.has(row.dataset)) throw new Error('Export repeats a progress dataset');
    prepared.set(row.dataset, expected);
  }
  if (!prepared.size) throw new Error('Export contains no progress rows');

  if (mode === '--dry-run') {
    for (const { manifest } of prepared.values()) {
      console.log(manifest.dataset + ': revision ' + manifest.revision + ', ' + manifest.chunkCount
        + ' chunks, ' + manifest.byteCount + ' bytes');
    }
    return;
  }

  const { applicationDefault, initializeApp } = await import('firebase-admin/app');
  const { getAuth } = await import('firebase-admin/auth');
  const { getFirestore } = await import('firebase-admin/firestore');
  if (process.env.FIRESTORE_EMULATOR_HOST || process.env.FIREBASE_AUTH_EMULATOR_HOST) {
    throw new Error('Unset emulator variables for the production import');
  }
  const app = initializeApp({ projectId: PROJECT, credential: applicationDefault() });
  const user = await getAuth(app).getUser(uid);
  if (user.disabled || !user.emailVerified) throw new Error('Target Firebase account must be active and email-verified');
  const db = getFirestore(app);
  for (const expected of prepared.values()) {
    console.log(expected.manifest.dataset + ': ' + await importDataset(db, uid, expected));
  }
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  run().catch(error => {
    // Database/credential errors can contain private project paths, account identifiers or data.
    const message = error?.code === undefined && !(error instanceof SyntaxError)
      ? error.message : 'Check the input JSON, local dependencies, and Firebase permissions';
    console.error('Migration stopped: ' + message);
    process.exitCode = 1;
  });
}
