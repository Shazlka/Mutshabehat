import { test } from 'node:test';
import assert from 'node:assert/strict';
import { createHash } from 'node:crypto';
import { prepare, importDataset } from './migrate-neon-progress.mjs';

const khatma = () => ({
  account_id: 'neon-user',
  dataset: 'khatma',
  revision: 12,
  snapshot: {
    khatmas: [['khatma-id', '1', '1700000000', null, 'active', '5']],
    khatma_read_ayahs: [['khatma-id', '1', '1', '1', '1700000000']],
    reading_days: [],
    reading_days_legacy: [],
    reading_activity_events: [],
    reading_deletions: [],
  },
});
const memorization = () => ({
  account_id: 'neon-user',
  dataset: 'memorization',
  revision: 7,
  snapshot: {
    memorization_ayahs: [],
    memorization_batches: [],
    memorization_events: [],
    memorization_goals: [],
    memorization_meta: [['milestones_seen', '[]']],
  },
});

function memoryFirestore() {
  const docs = new Map();
  const manifestPath = 'users/firebase-user/progress/khatma';
  let beforeTransaction;
  let pendingFailurePath;
  const snapshot = path => ({ exists: docs.has(path), data: () => docs.get(path) });
  const create = (path, data) => {
    if (pendingFailurePath === path) {
      pendingFailurePath = undefined;
      throw new Error('Interrupted staging');
    }
    if (docs.has(path)) throw Object.assign(new Error('Exists'), { code: 6 });
    docs.set(path, data);
  };
  function collection(path) {
    return { doc(id) {
      const full = path + '/' + id;
      return {
        path: full,
        collection: segment => collection(full + '/' + segment),
        get: async () => snapshot(full),
        create: async data => create(full, data),
      };
    } };
  }
  return {
    docs,
    manifestPath,
    beforeTransaction(callback) { beforeTransaction = callback; },
    failOnce(path) { pendingFailurePath = path; },
    db: {
      collection,
      getAll: async (...refs) => refs.map(ref => snapshot(ref.path)),
      runTransaction: async apply => {
        beforeTransaction?.();
        const mutations = [];
        await apply({
          get: ref => ref.get(),
          create: (ref, data) => mutations.push([ref.path, data]),
        });
        for (const [path, data] of mutations) create(path, data);
      },
    },
  };
}

test('preserves a populated Khatma snapshot and the Neon revision', () => {
  const input = khatma();
  const prepared = prepare(input);
  const bytes = Buffer.concat(prepared.chunks);
  assert.deepEqual(JSON.parse(bytes), input.snapshot);
  assert.equal(prepared.manifest.revision, 12);
  assert.equal(prepared.manifest.sha256, createHash('sha256').update(bytes).digest('hex'));
});

test('splits a multibyte snapshot without altering its contents', () => {
  const input = memorization();
  input.snapshot.memorization_goals.push(['goal-id', JSON.stringify({ title: 'ق'.repeat(262100) })]);
  const prepared = prepare(input);
  assert.equal(prepared.manifest.chunkCount, 2);
  assert.equal(prepared.chunks[0].length, 524288);
  assert.deepEqual(JSON.parse(Buffer.concat(prepared.chunks)), input.snapshot);
  assert.equal(prepare(input).manifest.uploadId, prepared.manifest.uploadId);
});

test('rejects unrelated fields, malformed rows, datasets and metadata', () => {
  const input = memorization();
  assert.throws(() => prepare({ ...input, dataset: ['memorization'] }), /Invalid Neon/);
  assert.throws(() => prepare({ ...input, snapshot: { ...input.snapshot, quran: [] } }), /Unexpected/);
  assert.throws(() => prepare({ ...input, revision: 0 }), /Invalid Neon/);
  input.snapshot.memorization_meta[0][0] = 'private_setting';
  assert.throws(() => prepare(input), /Invalid snapshot rows/);
  input.snapshot.memorization_meta[0][0] = 'milestones_seen';
  input.snapshot.memorization_goals.push(['goal-id']);
  assert.throws(() => prepare(input), /Invalid snapshot rows/);
});

test('rejects snapshots larger than the manifest limit', () => {
  const input = memorization();
  input.snapshot.memorization_goals = Array.from({ length: 40 }, (_, i) => [String(i), 'ق'.repeat(262100)]);
  assert.throws(() => prepare(input), /exceeds 16 MiB/);
});

test('verifies import, preserves it on retries and refuses to overwrite', async () => {
  const { db, docs, manifestPath } = memoryFirestore();
  const expected = prepare(khatma());
  assert.equal(await importDataset(db, 'firebase-user', expected), 'verified');
  assert.equal(await importDataset(db, 'firebase-user', expected), 'already imported');
  assert.deepEqual(docs.get(manifestPath), expected.manifest);
  const revised = khatma();
  revised.revision++;
  await assert.rejects(importDataset(db, 'firebase-user', prepare(revised)), /already has different/);
  assert.equal(docs.get(manifestPath).revision, 12);
});

test('a partial stage can be resumed without publishing a partial snapshot', async () => {
  const store = memoryFirestore();
  const input = khatma();
  input.snapshot.khatmas[0][0] = 'ق'.repeat(262144);
  const expected = prepare(input);
  const prefix = store.manifestPath + '/uploads/' + expected.manifest.uploadId + '/chunks/';
  store.failOnce(prefix + '01');
  await assert.rejects(importDataset(store.db, 'firebase-user', expected), /Interrupted staging/);
  assert.equal(store.docs.has(store.manifestPath), false);
  assert.equal(store.docs.has(prefix + '00'), true);
  assert.equal(await importDataset(store.db, 'firebase-user', expected), 'verified');
});

test('keeps a concurrently written manifest and fails closed on corrupt chunks', async () => {
  const store = memoryFirestore();
  const expected = prepare(khatma());
  const competing = { ...expected.manifest, revision: 99 };
  store.beforeTransaction(() => store.docs.set(store.manifestPath, competing));
  await assert.rejects(importDataset(store.db, 'firebase-user', expected), /changed during import/);
  assert.equal(store.docs.get(store.manifestPath), competing);

  const second = memoryFirestore();
  await importDataset(second.db, 'firebase-user', expected);
  second.docs.set(second.manifestPath + '/uploads/' + expected.manifest.uploadId + '/chunks/00', { payload: Buffer.from('corrupt') });
  await assert.rejects(importDataset(second.db, 'firebase-user', expected), /differs from the source/);
});
