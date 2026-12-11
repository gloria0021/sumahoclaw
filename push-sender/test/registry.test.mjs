import { test } from 'node:test';
import assert from 'node:assert/strict';
import { mkdtemp, readFile, rm } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { Registry } from '../lib/registry.mjs';

test('重なった保存も失敗せず、最後の状態が残る', async () => {
  const dir = await mkdtemp(join(tmpdir(), 'push-registry-'));
  try {
    const registry = await Registry.open(dir);
    await registry.upsert({ deviceId: 'a', fcmToken: 't-a', contentKey: 'k', label: 'A' });
    // 登録の更新と送った結果の保存を同時に走らせる
    await Promise.all([
      registry.upsert({ deviceId: 'b', fcmToken: 't-b', contentKey: 'k', label: 'B' }),
      registry.markSent('a'),
      registry.markSent('a', 'unregistered'),
      registry.upsert({ deviceId: 'c', fcmToken: 't-c', contentKey: 'k', label: 'C' }),
    ]);
    const saved = JSON.parse(await readFile(join(dir, 'devices.json'), 'utf8'));
    assert.deepEqual(saved.map((d) => d.deviceId).sort(), ['a', 'b', 'c']);
    assert.equal(saved.find((d) => d.deviceId === 'a').lastError, 'unregistered');
    const reopened = await Registry.open(dir);
    assert.equal(reopened.devices.length, 3);
  } finally {
    await rm(dir, { recursive: true, force: true });
  }
});
