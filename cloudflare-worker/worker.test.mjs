import { readFile } from 'node:fs/promises';
import test from 'node:test';
import assert from 'node:assert/strict';

const source = await readFile(new URL('./worker.js', import.meta.url), 'utf8');
const { default: worker } = await import(`data:text/javascript;base64,${Buffer.from(source).toString('base64')}`);
const env = { BOT_TOKEN: 'test-token' };
const authorized = { Authorization: 'Bearer test-token' };

test('missing secret and unauthorized requests fail closed', async () => {
  assert.equal((await worker.fetch(new Request('https://worker.example/getUpdates'), {})).status, 503);
  assert.equal((await worker.fetch(new Request('https://worker.example/getUpdates'), env)).status, 401);
});

test('only a single method path and GET/POST are accepted', async () => {
  for (const path of ['/nested/sendMessage', '/sendMessage/', '/']) {
    const response = await worker.fetch(new Request(`https://worker.example${path}`, { headers: authorized }), env);
    assert.equal(response.status, 404);
  }
  assert.equal((await worker.fetch(new Request('https://worker.example/sendMessage', {
    method: 'DELETE', headers: authorized,
  }), env)).status, 404);
});

test('forwards form and query to Telegram without Authorization', async (t) => {
  t.mock.method(globalThis, 'fetch', async (request) => {
    assert.equal(request.url, 'https://api.telegram.org/bottest-token/sendMessage?x=1');
    assert.equal(request.method, 'POST');
    assert.equal(request.headers.get('Authorization'), null);
    assert.equal(await request.text(), 'chat_id=1&text=hello');
    return Response.json({ ok: true });
  });
  const response = await worker.fetch(new Request('https://worker.example/sendMessage?x=1', {
    method: 'POST', headers: authorized, body: 'chat_id=1&text=hello',
  }), env);
  assert.deepEqual(await response.json(), { ok: true });
});

test('health hides bot details and maps upstream failure', async (t) => {
  t.mock.method(globalThis, 'fetch', async () => Response.json({ ok: true, result: { id: 123 } }));
  const response = await worker.fetch(new Request('https://worker.example/health'), env);
  assert.equal(await response.text(), 'OK');
  globalThis.fetch.mock.mockImplementation(async () => { throw new Error('offline'); });
  assert.equal((await worker.fetch(new Request('https://worker.example/health'), env)).status, 502);
});
