// 通知の本文を作る・暗号化する（spec 011 research R13、contracts/fcm-message.md）。
// 応答の選び方と文の作り方は、アプリの core/notify/ReplyCompletion.kt（spec 006）を写したもの。両方を同じに保つ。
import { createCipheriv, createDecipheriv, createHash, randomBytes } from 'node:crypto';

export const PROTOCOL = 'sumahoclaw-push-v1';
export const MESSAGE_VERSION = '1';
/** 本文の JSON の上限（UTF-8 のバイト数）。FCM の data は全体で 4,096 バイトまで（research R13）。 */
export const BODY_LIMIT_BYTES = 2800;
/** 応答の冒頭の長さ（アプリの REPLY_TEXT_LIMIT と同じ）。 */
export const REPLY_TEXT_LIMIT = 300;

export const b64url = (buf) => Buffer.from(buf).toString('base64url');
export const fromB64url = (text) => Buffer.from(text, 'base64url');
export const sha256hex = (text) => createHash('sha256').update(text ?? '').digest('hex');

/** 出来事の識別（AAD と collapse_key に使う）。アプリの PushMessage.ref と同じ。 */
export function refOf(kind, data) {
  switch (kind) {
    case 'reply': return data.sessionKey ?? '';
    case 'approval':
    case 'approval-resolved': return `${data.approvalKind ?? ''}:${data.approvalId ?? ''}`;
    case 'automation': return `${data.jobId ?? ''}:${data.runAt ?? ''}`;
    default: return '';
  }
}

export const aadOf = (kind, at, ref) => Buffer.from(`${PROTOCOL}|${kind}|${at}|${ref}`, 'utf8');

/** AES-256-GCM。nonce 12 バイト ‖ 暗号文 ‖ tag 16 バイト を base64url にする。 */
export function encryptBody(keyB64url, aad, json, nonce = randomBytes(12)) {
  const key = fromB64url(keyB64url);
  if (key.length !== 32) throw new Error('content key must be 32 bytes');
  const cipher = createCipheriv('aes-256-gcm', key, nonce);
  cipher.setAAD(aad);
  const body = Buffer.concat([cipher.update(Buffer.from(JSON.stringify(json), 'utf8')), cipher.final()]);
  return b64url(Buffer.concat([nonce, body, cipher.getAuthTag()]));
}

export function decryptBody(keyB64url, aad, sealed) {
  const raw = fromB64url(sealed);
  const decipher = createDecipheriv('aes-256-gcm', fromB64url(keyB64url), raw.subarray(0, 12));
  decipher.setAAD(aad);
  decipher.setAuthTag(raw.subarray(raw.length - 16));
  const plain = Buffer.concat([decipher.update(raw.subarray(12, raw.length - 16)), decipher.final()]);
  return JSON.parse(plain.toString('utf8'));
}

const bytes = (value) => Buffer.byteLength(JSON.stringify(value), 'utf8');

/**
 * 承認の本文を上限に収める。収まらなければ内容（detail）を文字の境で縮め、末尾に「…」と truncated を付ける。
 * それでも収まらなければ、対象・警告も落とす。
 */
export function fitApproval(body) {
  if (bytes(body) <= BODY_LIMIT_BYTES) return body;
  const fitted = { ...body, truncated: true };
  const chars = Array.from(body.detail ?? '');
  let low = 0;
  let high = chars.length;
  while (low < high) {
    const mid = Math.ceil((low + high) / 2);
    if (bytes({ ...fitted, detail: chars.slice(0, mid).join('') + '…' }) <= BODY_LIMIT_BYTES) low = mid;
    else high = mid - 1;
  }
  fitted.detail = chars.slice(0, low).join('') + '…';
  if (bytes(fitted) > BODY_LIMIT_BYTES) {
    delete fitted.target;
    delete fitted.warning;
  }
  return fitted;
}

// ---- 応答（アプリの ReplyCompletion.kt と Parse.message の一部を写す） ----

const TEXT_TYPES = new Set(['text', 'input_text', 'output_text']);
const IMAGE_TYPES = new Set(['image', 'image_url', 'input_image', 'output_image']);
const MEDIA_LINE = /^\s*MEDIA:\s*(\S.*?)\s*$/;
const IMAGE_EXT = /\.(png|jpe?g|gif|webp|bmp|heic|heif|avif)(\?.*)?$/i;

function roleOf(message) {
  const role = String(message?.role ?? '').trim().toLowerCase();
  if (role === 'user' || role === 'assistant') return role;
  return 'other';
}

/** 本文の文字と、画像があるか。`MEDIA:` の行は本文から外す（画像の行は画像として数える）。 */
function partsOf(message) {
  const texts = [];
  let image = false;
  const content = message?.content;
  const pushText = (text) => {
    if (typeof text !== 'string' || !text.trim()) return;
    let fenced = false;
    const kept = text.split('\n').filter((line) => {
      if (line.trimStart().startsWith('```')) fenced = !fenced;
      const media = fenced ? null : line.match(MEDIA_LINE)?.[1]?.replace(/^[`"' ]+|[`"' ]+$/g, '');
      if (!media) return true;
      if (IMAGE_EXT.test(media)) image = true;
      return false;
    });
    const joined = kept.join('\n').trim();
    if (joined) texts.push(joined);
  };
  if (typeof content === 'string') pushText(content);
  else if (Array.isArray(content)) {
    for (const part of content) {
      const type = part?.type ?? 'text';
      if (TEXT_TYPES.has(type)) pushText(part.text ?? part.content);
      else if (IMAGE_TYPES.has(type)) image = true;
      else if (type === 'attachment' && (part.attachment?.kind === 'image' || String(part.attachment?.mimeType ?? '').startsWith('image/'))) image = true;
    }
  }
  return { texts, image };
}

function isErrorMessage(message) {
  return message?.isError === true || message?.stopReason === 'error' || message?.stopReason === 'aborted';
}

/** 画面に出ない・お知らせ扱いの記録（アプリの hidden・notice の主なもの）。 */
function isNoticeOrHidden(message) {
  const meta = message?.__openclaw;
  if (meta?.kind === 'compaction' || meta?.kind === 'reset') return true;
  const provenance = message?.provenance ?? meta?.provenance;
  if (provenance?.kind === 'internal_system') return true;
  return message?.model === 'gateway-injected';
}

/** 履歴の 1 件の id（アプリの ChatMessage.id と同じ作り方。通知の重ね出しを防ぐ印）。 */
export function messageId(message, index) {
  return message?.__openclaw?.id ?? `i${index}-${message?.timestamp ?? 0}`;
}

/** 自動化の結果が会話に直接届いたもの（`openclawAutomation.kind = cron`。アプリの ChatMessage.automationResult と同じ）。 */
export function isAutomationResult(message) {
  return message?.openclawAutomation?.kind === 'cron';
}

/**
 * 自動化の実行の結果として会話に届いたメッセージ（そのジョブの、実行の始まり以降のもの。アプリの automationResultFor と同じ）。
 * 無ければ null。形は replyToNotify と同じ。
 */
export function automationResultFor(messages, jobId, runAt) {
  const list = messages ?? [];
  for (let index = list.length - 1; index >= 0; index--) {
    const message = list[index];
    if (!isAutomationResult(message) || message.openclawAutomation?.jobId !== jobId) continue;
    if (typeof runAt === 'number' && (typeof message.timestamp === 'number' ? message.timestamp : 0) < runAt) continue;
    const { texts, image } = partsOf(message);
    if (texts.length === 0 && !image) continue;
    return { id: messageId(message, index), markdown: texts.join('\n'), image, automation: true };
  }
  return null;
}

/**
 * 通知にする応答。最後の利用者の文より後の、最後のエージェントの応答（エラー・お知らせは除く）。
 * automation は自動化の結果か（通知の種類「自動化」で決める）。
 */
export function replyToNotify(messages) {
  const list = (messages ?? []).map((message, index) => ({ message, index }));
  let lastUser = -1;
  list.forEach(({ message }, i) => { if (roleOf(message) === 'user' && !isNoticeOrHidden(message)) lastUser = i; });
  for (let i = list.length - 1; i > lastUser; i--) {
    const { message, index } = list[i];
    if (roleOf(message) !== 'assistant' || isErrorMessage(message) || isNoticeOrHidden(message)) continue;
    const { texts, image } = partsOf(message);
    if (texts.length === 0 && !image) continue;
    return {
      id: messageId(message, index),
      markdown: texts.join('\n'),
      image,
      automation: isAutomationResult(message),
    };
  }
  return null;
}

/** Markdown の記号を落とした文。改行は残し、行の中の空白は 1 つに、空行は 1 つまでにまとめる（アプリの plainText と同じ）。 */
export function plainText(markdown) {
  return markdown
    .replace(/\r\n?/g, '\n')
    .replace(/```[^\n]*\n?/g, '')
    .replace(/`([^`]*)`/g, '$1')
    .replace(/!\[([^\]]*)]\([^)]*\)/g, '$1')
    .replace(/\[([^\]]*)]\([^)]*\)/g, '$1')
    .replace(/^[ \t]{0,3}(#{1,6}|>+|[-*+]|\d+\.)[ \t]+/gm, '')
    .replace(/(\*\*|__|~~)(.+?)\1/g, '$2')
    .replace(/(?<![\w*])[*_](?!\s)(.+?)(?<!\s)[*_](?![\w*])/g, '$1')
    .replace(/<[^>]+>/g, '')
    .replace(/[^\S\n]+/g, ' ')
    .replace(/ ?\n ?/g, '\n')
    .replace(/\n{3,}/g, '\n\n')
    .trim();
}

/** 通知の冒頭。文が無く画像だけなら空にして image を立てる（「画像」の言葉は端末が付ける）。 */
export function replyBody(reply, { agentName, sessionTitle }) {
  const text = plainText(reply.markdown);
  const chars = Array.from(text);
  const clipped = chars.length <= REPLY_TEXT_LIMIT ? text : chars.slice(0, REPLY_TEXT_LIMIT).join('').trimEnd() + '…';
  const body = { agentName, sessionTitle, text: clipped, replyId: reply.id };
  if (!clipped && reply.image) body.image = true;
  return body;
}
