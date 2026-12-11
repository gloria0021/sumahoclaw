// 端末の宛先と送り手自身の機器の鍵の保存（spec 011 data-model）。ファイルは権限 600、フォルダは 700。
import { chmod, mkdir, readFile, rename, writeFile } from 'node:fs/promises';
import { join } from 'node:path';

export async function readJson(path, fallback) {
  try {
    return JSON.parse(await readFile(path, 'utf8'));
  } catch (error) {
    if (error.code === 'ENOENT') return fallback;
    throw error;
  }
}

/** 書きかけを残さないよう、隣に書いてから置き換える。 */
export async function writeJsonPrivate(path, value) {
  const temp = `${path}.tmp`;
  await writeFile(temp, JSON.stringify(value, null, 2) + '\n', { mode: 0o600 });
  await chmod(temp, 0o600);
  await rename(temp, path);
}

export class Registry {
  #path;
  #devices = [];
  /** 保存を 1 本に並べる（登録と送った結果の保存が重なっても、同じ書きかけのファイルを取り合わない。コードレビュー 2026-12-11）。 */
  #saving = Promise.resolve();

  constructor(stateDir) {
    this.#path = join(stateDir, 'devices.json');
  }

  static async open(stateDir) {
    await mkdir(stateDir, { recursive: true, mode: 0o700 });
    const registry = new Registry(stateDir);
    registry.#devices = await readJson(registry.#path, []);
    return registry;
  }

  get devices() { return this.#devices; }

  find(deviceId) { return this.#devices.find((d) => d.deviceId === deviceId) ?? null; }

  async upsert({ deviceId, fcmToken, contentKey, label }) {
    const now = Date.now();
    const previous = this.find(deviceId);
    const entry = { deviceId, fcmToken, contentKey, label: label ?? previous?.label ?? null, registeredAt: now, lastSentAt: previous?.lastSentAt ?? null, lastError: null };
    // 同じ宛先を別の機器の id で持たない（端末のデータを消して入れ直したときなど）
    this.#devices = this.#devices.filter((d) => d.deviceId !== deviceId && d.fcmToken !== fcmToken).concat(entry);
    await this.#save();
    return entry;
  }

  async remove(deviceId) {
    const before = this.#devices.length;
    this.#devices = this.#devices.filter((d) => d.deviceId !== deviceId);
    if (this.#devices.length !== before) await this.#save();
  }

  async markSent(deviceId, error = null) {
    const entry = this.find(deviceId);
    if (!entry) return;
    if (error) entry.lastError = error;
    else {
      entry.lastSentAt = Date.now();
      entry.lastError = null;
    }
    await this.#save();
  }

  /** 呼んだ時点の中身ではなく、順番が来たときの最新の中身を書く。前の保存が失敗しても次は書く。 */
  #save() {
    const next = this.#saving.catch(() => {}).then(() => writeJsonPrivate(this.#path, this.#devices));
    this.#saving = next;
    return next;
  }
}
