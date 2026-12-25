/*
 * Build the self-hosted zh-CN display face 'TM Display CJK'.
 *
 * Source font: Smiley Sans (得意黑) by atelierAnchor, OFL-1.1, taken unmodified from
 *   node_modules/@fontsource/smiley-sans/files/smiley-sans-chinese-simplified-400-italic.woff2
 *
 * Pipeline: woff2 -> sfnt (wawoff2) -> collect cmap (harfbuzzjs) -> keep CJK code points only
 *   -> chunk by frequency slices -> subset each chunk (harfbuzzjs hb-subset wasm)
 *   -> keep only name IDs 0/13/14 from the source, then write a fresh name table naming the face
 *      'TM Display CJK' (IDs 1-6) and rebuild the sfnt (offsets, padding, checksums)
 *   -> assert no Reserved Font Name remains anywhere in the font
 *   -> woff2 (wawoff2) -> src/assets/fonts/tm-display-cjk/*.woff2 + src/styles/fonts-display-cjk.css
 *
 * Why renamed: the license reserves the font names "Smiley" and "得意黑". A subset is a Modified
 * Version under the OFL, so it must not carry a Reserved Font Name. Every output is named
 * 'TM Display CJK' (IDs 1-6, so CoreText and other strict loaders see a complete family name) and
 * otherwise keeps only the upstream copyright (0), license (13) and license URL (14).
 *
 * Frequency slices: scripts/data/noto-sans-sc-slices.json is Google Fonts' Noto Sans SC
 * unicode-range slicing, copied from @fontsource/noto-sans-sc@5.2.8 unicode.json via jsDelivr
 * (https://cdn.jsdelivr.net/npm/@fontsource/noto-sans-sc@5.2.8/unicode.json).
 *
 * Usage: npm run fonts:display
 */
import { mkdirSync, readFileSync, readdirSync, rmSync, writeFileSync } from 'node:fs';
import { createRequire } from 'node:module';
import { dirname, join, relative, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import wawoff2 from 'wawoff2';
import { Blob as HbBlob, Face as HbFace } from 'harfbuzzjs';

const __dirname = dirname(fileURLToPath(import.meta.url));
const require = createRequire(import.meta.url);

const ROOT = resolve(__dirname, '..');
const PKG_DIR = resolve(ROOT, 'node_modules/@fontsource/smiley-sans');
const SOURCE_WOFF2 = join(PKG_DIR, 'files/smiley-sans-chinese-simplified-400-italic.woff2');
const SOURCE_LICENSE = join(PKG_DIR, 'LICENSE');
const SLICES_JSON = resolve(__dirname, 'data/noto-sans-sc-slices.json');
const FONT_OUT_DIR = resolve(ROOT, 'src/assets/fonts/tm-display-cjk');
const CSS_OUT = resolve(ROOT, 'src/styles/fonts-display-cjk.css');
const CSS_URL_PREFIX = '../assets/fonts/tm-display-cjk/';
const rel = (p) => relative(ROOT, p).replaceAll('\\', '/');

const FAMILY = 'TM Display CJK';
const SUBFAMILY = 'Regular';
const POSTSCRIPT_NAME = 'TMDisplayCJK-Regular';
const FALLBACK_VERSION = 'Version 2.001'; // used only if the source's name ID 5 mentions an RFN
const SAMPLE = '从报名表到总决赛，一张赛程单。';

// Only CJK goes into the display face; Latin is rendered by Archivo earlier in the stack, so a
// Latin-only page must never match any unicode-range below.
const CJK_RANGES = [
  [0x3000, 0x303f], // CJK Symbols and Punctuation
  [0x3400, 0x4dbf], // CJK Unified Ideographs Extension A
  [0x4e00, 0x9fff], // CJK Unified Ideographs
  [0xf900, 0xfaff], // CJK Compatibility Ideographs
  [0xff00, 0xffef], // Halfwidth and Fullwidth Forms
];

// Reserved Font Names declared in the Smiley Sans LICENSE.
const RFN_PATTERNS = [/smiley/i, /得意黑/];

// hb-subset.h (HarfBuzz 15.0.0, bundled by harfbuzzjs 1.6.4): hb_subset_sets_t
const HB_SUBSET_SETS_NAME_ID = 4;
// hb-subset.h: hb_subset_flags_t. Without this, hb-subset adds bidi-mirrored partners to the cmap
// (e.g. U+FF1C pulls in U+FF1E), so a code point would sit in two chunks. CJK headlines are LTR.
const HB_SUBSET_FLAGS_NO_BIDI_CLOSURE = 0x800;
// hb-common.h: hb_memory_mode_t
const HB_MEMORY_MODE_READONLY = 1;
// Name IDs kept in every output: copyright, license description, license info URL.
const KEEP_NAME_IDS = [0, 13, 14];

function isCjk(cp) {
  return CJK_RANGES.some(([lo, hi]) => cp >= lo && cp <= hi);
}

function parseUnicodeRange(str) {
  const out = [];
  for (const part of str.split(',')) {
    const m = part.trim().match(/^U\+([0-9a-f]+)(?:-([0-9a-f]+))?$/i);
    if (!m) throw new Error(`Bad unicode-range token: ${JSON.stringify(part)}`);
    const lo = parseInt(m[1], 16);
    const hi = m[2] ? parseInt(m[2], 16) : lo;
    for (let cp = lo; cp <= hi; cp++) out.push(cp);
  }
  return out;
}

function formatUnicodeRange(cps) {
  const sorted = [...cps].sort((a, b) => a - b);
  const hex = (cp) => cp.toString(16).toUpperCase().padStart(4, '0');
  const parts = [];
  for (let i = 0; i < sorted.length; ) {
    let j = i;
    while (j + 1 < sorted.length && sorted[j + 1] === sorted[j] + 1) j++;
    parts.push(i === j ? `U+${hex(sorted[i])}` : `U+${hex(sorted[i])}-${hex(sorted[j])}`);
    i = j + 1;
  }
  return parts.join(', ');
}

/** Slice key "[4]" -> { order: 4, file: "s004" }; any non-numeric key sorts after numeric ones. */
function describeSlice(key, position) {
  const m = key.match(/^\[(\d+)\]$/);
  if (m) return { order: Number(m[1]), file: `s${m[1].padStart(3, '0')}` };
  return { order: 1e6 + position, file: key.toLowerCase().replace(/[^a-z0-9]+/g, '-') };
}

// ---------------------------------------------------------------------------------------------
// sfnt helpers

function readTables(sfnt) {
  const view = new DataView(sfnt.buffer, sfnt.byteOffset, sfnt.byteLength);
  const numTables = view.getUint16(4);
  const tables = new Map();
  for (let i = 0; i < numTables; i++) {
    const rec = 12 + i * 16;
    const tag = String.fromCharCode(...sfnt.subarray(rec, rec + 4));
    tables.set(tag, sfnt.subarray(view.getUint32(rec + 8), view.getUint32(rec + 8) + view.getUint32(rec + 12)));
  }
  return tables;
}

function decodeNameTable(sfnt) {
  const name = readTables(sfnt).get('name');
  if (!name) return [];
  const view = new DataView(name.buffer, name.byteOffset, name.byteLength);
  const count = view.getUint16(2);
  const storage = view.getUint16(4);
  const records = [];
  for (let i = 0; i < count; i++) {
    const r = 6 + i * 12;
    const platformId = view.getUint16(r);
    const encodingId = view.getUint16(r + 2);
    const languageId = view.getUint16(r + 4);
    const nameId = view.getUint16(r + 6);
    const length = view.getUint16(r + 8);
    const offset = storage + view.getUint16(r + 10);
    const raw = name.subarray(offset, offset + length);
    let text;
    if (platformId === 0 || platformId === 3) {
      text = '';
      for (let k = 0; k + 1 < raw.length; k += 2) text += String.fromCharCode((raw[k] << 8) | raw[k + 1]);
    } else {
      text = new TextDecoder('latin1').decode(raw);
    }
    records.push({ platformId, encodingId, languageId, nameId, text });
  }
  return records;
}

function rfnNameRecords(sfnt) {
  return decodeNameTable(sfnt).filter((r) => RFN_PATTERNS.some((re) => re.test(r.text)));
}

const hasRfn = (text) => RFN_PATTERNS.some((re) => re.test(text));

/** Windows / Unicode BMP / en-US records by name ID. */
function windowsEnglishNames(sfnt) {
  const out = new Map();
  for (const r of decodeNameTable(sfnt)) {
    if (r.platformId === 3 && r.encodingId === 1 && r.languageId === 0x409) out.set(r.nameId, r.text);
  }
  return out;
}

/** Name strings for IDs 1-6, shared by every chunk. ID 5 comes from the source unless it names the RFN. */
function renamedIdentity(sourceSfnt) {
  const upstream = windowsEnglishNames(sourceSfnt).get(5);
  const versionString = upstream && !hasRfn(upstream) ? upstream : FALLBACK_VERSION;
  const version = versionString.replace(/^Version\s+/i, '');
  return new Map([
    [1, FAMILY],
    [2, SUBFAMILY],
    [3, `${FAMILY} ${SUBFAMILY}; ${version}`],
    [4, FAMILY],
    [5, versionString],
    [6, POSTSCRIPT_NAME],
  ]);
}

function encodeUtf16be(text) {
  const out = new Uint8Array(text.length * 2);
  for (let i = 0; i < text.length; i++) {
    out[i * 2] = text.charCodeAt(i) >> 8;
    out[i * 2 + 1] = text.charCodeAt(i) & 0xff;
  }
  return out;
}

/** Serialize a format-0 name table; records are sorted by platform, encoding, language, name ID. */
function serializeNameTable(records) {
  const sorted = [...records].sort(
    (a, b) =>
      a.platformId - b.platformId || a.encodingId - b.encodingId || a.languageId - b.languageId || a.nameId - b.nameId
  );
  const strings = sorted.map((r) => encodeUtf16be(r.text));
  const storageOffset = 6 + 12 * sorted.length;
  const storageLength = strings.reduce((n, s) => n + s.length, 0);
  if (storageOffset + storageLength > 0xffff) throw new Error('name table too large for 16-bit offsets');
  const out = new Uint8Array(storageOffset + storageLength);
  const view = new DataView(out.buffer);
  view.setUint16(0, 0); // format
  view.setUint16(2, sorted.length);
  view.setUint16(4, storageOffset);
  let stringOffset = 0;
  sorted.forEach((r, i) => {
    const rec = 6 + i * 12;
    view.setUint16(rec, r.platformId);
    view.setUint16(rec + 2, r.encodingId);
    view.setUint16(rec + 4, r.languageId);
    view.setUint16(rec + 6, r.nameId);
    view.setUint16(rec + 8, strings[i].length);
    view.setUint16(rec + 10, stringOffset);
    out.set(strings[i], storageOffset + stringOffset);
    stringOffset += strings[i].length;
  });
  return out;
}

/** Sum of big-endian uint32 words, zero-padding the tail (OpenType table checksum). */
function checksum(bytes) {
  let sum = 0;
  const full = bytes.length & ~3;
  for (let i = 0; i < full; i += 4) {
    sum = (sum + ((bytes[i] << 24) | (bytes[i + 1] << 16) | (bytes[i + 2] << 8) | bytes[i + 3])) >>> 0;
  }
  if (full < bytes.length) {
    let last = 0;
    for (let i = full; i < full + 4; i++) last = (last << 8) | (i < bytes.length ? bytes[i] : 0);
    sum = (sum + last) >>> 0;
  }
  return sum;
}

const HEAD_CHECKSUM_ADJUSTMENT = 8; // byte offset inside 'head'

/**
 * Re-serialize an sfnt with some tables replaced: tables in tag order, 4-byte aligned and
 * zero-padded, fresh per-table checksums (head summed with checkSumAdjustment = 0), and
 * head.checkSumAdjustment = 0xB1B0AFBA - checksum(whole font).
 */
function rebuildSfnt(sfnt, replacements) {
  const view = new DataView(sfnt.buffer, sfnt.byteOffset, sfnt.byteLength);
  const entries = [...readTables(sfnt)].map(([tag, data]) => ({ tag, data: (replacements.get(tag) ?? data).slice() }));
  entries.sort((a, b) => (a.tag < b.tag ? -1 : a.tag > b.tag ? 1 : 0));
  const head = entries.find((e) => e.tag === 'head');
  if (!head) throw new Error('sfnt has no head table');
  new DataView(head.data.buffer).setUint32(HEAD_CHECKSUM_ADJUSTMENT, 0);

  const numTables = entries.length;
  const pow2 = 2 ** Math.floor(Math.log2(numTables));
  let offset = 12 + 16 * numTables;
  for (const e of entries) {
    e.offset = offset;
    offset += (e.data.length + 3) & ~3;
  }
  const out = new Uint8Array(offset);
  const outView = new DataView(out.buffer);
  outView.setUint32(0, view.getUint32(0)); // sfntVersion
  outView.setUint16(4, numTables);
  outView.setUint16(6, pow2 * 16); // searchRange
  outView.setUint16(8, Math.log2(pow2)); // entrySelector
  outView.setUint16(10, numTables * 16 - pow2 * 16); // rangeShift
  entries.forEach((e, i) => {
    const rec = 12 + i * 16;
    for (let k = 0; k < 4; k++) out[rec + k] = e.tag.charCodeAt(k);
    outView.setUint32(rec + 4, checksum(e.data));
    outView.setUint32(rec + 8, e.offset);
    outView.setUint32(rec + 12, e.data.length);
    out.set(e.data, e.offset);
  });
  outView.setUint32(head.offset + HEAD_CHECKSUM_ADJUSTMENT, (0xb1b0afba - checksum(out)) >>> 0);
  return out;
}

/** Re-read a rebuilt sfnt and check its directory, alignment and checksums from scratch. */
function sfntChecksumErrors(sfnt) {
  const view = new DataView(sfnt.buffer, sfnt.byteOffset, sfnt.byteLength);
  const errors = [];
  const numTables = view.getUint16(4);
  let prevTag = '';
  for (let i = 0; i < numTables; i++) {
    const rec = 12 + i * 16;
    const tag = String.fromCharCode(...sfnt.subarray(rec, rec + 4));
    const offset = view.getUint32(rec + 8);
    const length = view.getUint32(rec + 12);
    if (tag <= prevTag) errors.push(`table directory not sorted at ${tag}`);
    if (offset % 4) errors.push(`${tag} not 4-byte aligned`);
    if (offset + length > sfnt.length) errors.push(`${tag} out of bounds`);
    const data = sfnt.slice(offset, offset + length);
    if (tag === 'head') new DataView(data.buffer).setUint32(HEAD_CHECKSUM_ADJUSTMENT, 0);
    if (checksum(data) !== view.getUint32(rec + 4)) errors.push(`${tag} checksum mismatch`);
    prevTag = tag;
  }
  if (sfnt.length % 4) errors.push('font length not a multiple of 4');
  if (checksum(sfnt) !== 0xb1b0afba) errors.push('head.checkSumAdjustment mismatch');
  return errors;
}

/** Replace the name table: IDs 1-6 from `identity`, IDs 0/13/14 as hb-subset left them. */
function renameFont(sfnt, identity) {
  const kept = windowsEnglishNames(sfnt);
  const texts = new Map(identity);
  for (const id of KEEP_NAME_IDS) if (kept.has(id)) texts.set(id, kept.get(id));
  const records = [...texts].map(([nameId, text]) => ({ platformId: 3, encodingId: 1, languageId: 0x409, nameId, text }));
  return rebuildSfnt(sfnt, new Map([['name', serializeNameTable(records)]]));
}

/** Belt and braces: the RFN must not appear in any table, in Latin-1/UTF-8 or UTF-16BE. */
function rfnByteHits(sfnt) {
  const latin1 = new TextDecoder('latin1').decode(sfnt);
  let utf16be = '';
  for (let k = 0; k + 1 < sfnt.length; k += 2) utf16be += String.fromCharCode((sfnt[k] << 8) | sfnt[k + 1]);
  let utf16beOdd = '';
  for (let k = 1; k + 1 < sfnt.length; k += 2) utf16beOdd += String.fromCharCode((sfnt[k] << 8) | sfnt[k + 1]);
  const utf8Rfn = new TextDecoder('latin1').decode(new TextEncoder().encode('得意黑'));
  const hits = [];
  if (/smiley/i.test(latin1)) hits.push('"Smiley" (Latin-1)');
  if (latin1.includes(utf8Rfn)) hits.push('"得意黑" (UTF-8)');
  for (const s of [utf16be, utf16beOdd]) {
    if (/smiley/i.test(s)) hits.push('"Smiley" (UTF-16BE)');
    if (s.includes('得意黑')) hits.push('"得意黑" (UTF-16BE)');
  }
  return hits;
}

// ---------------------------------------------------------------------------------------------
// hb-subset (raw wasm exports; the harfbuzzjs JS wrapper only covers shaping)

async function loadSubsetter() {
  const wasmPath = require.resolve('harfbuzzjs/dist/harfbuzz-subset.wasm');
  const { instance } = await WebAssembly.instantiate(readFileSync(wasmPath), {});
  const hb = instance.exports;
  if (typeof hb._initialize === 'function') hb._initialize();
  return hb;
}

function createSubsetFace(hb, sfnt) {
  const dataPtr = hb.malloc(sfnt.byteLength);
  if (!dataPtr) throw new Error('hb-subset: malloc failed for source font');
  new Uint8Array(hb.memory.buffer).set(sfnt, dataPtr);
  const blob = hb.hb_blob_create(dataPtr, sfnt.byteLength, HB_MEMORY_MODE_READONLY, 0, 0);
  const face = hb.hb_face_create(blob, 0);
  hb.hb_blob_destroy(blob);
  if (!face || face === hb.hb_face_get_empty()) throw new Error('hb-subset: could not create face');
  // Preprocessing caches the source-face accelerators for repeated subsetting.
  const preprocessed = hb.hb_subset_preprocess(face);
  hb.hb_face_destroy(face);
  if (!preprocessed || preprocessed === hb.hb_face_get_empty()) {
    throw new Error('hb-subset: hb_subset_preprocess failed');
  }
  return {
    face: preprocessed,
    destroy() {
      hb.hb_face_destroy(preprocessed);
      hb.free(dataPtr);
    },
  };
}

function subsetToSfnt(hb, face, codePoints, nameIds) {
  const input = hb.hb_subset_input_create_or_fail();
  if (!input) throw new Error('hb-subset: hb_subset_input_create_or_fail failed');
  try {
    const unicodes = hb.hb_subset_input_unicode_set(input);
    for (const cp of codePoints) hb.hb_set_add(unicodes, cp);
    hb.hb_subset_input_set_flags(input, hb.hb_subset_input_get_flags(input) | HB_SUBSET_FLAGS_NO_BIDI_CLOSURE);
    const names = hb.hb_subset_input_set(input, HB_SUBSET_SETS_NAME_ID);
    hb.hb_set_clear(names);
    for (const id of nameIds) hb.hb_set_add(names, id);

    const result = hb.hb_subset_or_fail(face, input);
    if (!result) throw new Error('hb-subset: hb_subset_or_fail returned null');
    const blob = hb.hb_face_reference_blob(result);
    const length = hb.hb_blob_get_length(blob);
    const ptr = hb.hb_blob_get_data(blob, 0);
    // Copy out before freeing; re-read memory.buffer in case the heap grew.
    const bytes = new Uint8Array(hb.memory.buffer, ptr, length).slice();
    hb.hb_blob_destroy(blob);
    hb.hb_face_destroy(result);
    if (length === 0) throw new Error('hb-subset: produced an empty font');
    return bytes;
  } finally {
    hb.hb_subset_input_destroy(input);
  }
}

function collectUnicodes(sfnt) {
  return [...new HbFace(new HbBlob(sfnt)).collectUnicodes()];
}

// ---------------------------------------------------------------------------------------------

function buildChunks(fontCps) {
  const slices = JSON.parse(readFileSync(SLICES_JSON, 'utf8'));
  const described = Object.keys(slices)
    .map((key, position) => ({ key, ...describeSlice(key, position) }))
    .sort((a, b) => a.order - b.order);

  const assigned = new Set();
  const chunks = [];
  let overlaps = 0;
  for (const { key, file } of described) {
    const cps = [];
    for (const cp of parseUnicodeRange(slices[key])) {
      if (!fontCps.has(cp)) continue;
      if (assigned.has(cp)) {
        overlaps++;
        continue;
      }
      assigned.add(cp);
      cps.push(cp);
    }
    if (cps.length) chunks.push({ key, file, cps });
  }
  const rest = [...fontCps].filter((cp) => !assigned.has(cp));
  if (rest.length) chunks.push({ key: 'rest', file: 'rest', cps: rest });
  for (const c of chunks) c.cps.sort((a, b) => a - b);
  return { chunks, overlaps, restCount: rest.length };
}

function makeChunkSubsetter(hb, face) {
  // Shrinks (and stays shrunk) if one of the kept name IDs turns out to carry a Reserved Font Name.
  let nameIds = [...KEEP_NAME_IDS];
  return function subsetChunk(chunk) {
    for (;;) {
      const sfnt = subsetToSfnt(hb, face, chunk.cps, nameIds);
      const bad = rfnNameRecords(sfnt);
      if (!bad.length) return { sfnt, nameIds: [...nameIds] };
      const badIds = new Set(bad.map((r) => r.nameId));
      const next = nameIds.filter((id) => !badIds.has(id));
      if (next.length === nameIds.length) {
        throw new Error(
          `[${chunk.file}] Reserved Font Name in name ID(s) ${[...badIds].join(', ')} that hb-subset did not drop`
        );
      }
      console.warn(`  ! name ID(s) ${[...badIds].join(', ')} contain a Reserved Font Name; dropping them`);
      nameIds = next;
    }
  };
}

function assertChunk(chunk, sfnt, expectedNameIds) {
  const checksumErrors = sfntChecksumErrors(sfnt);
  if (checksumErrors.length) throw new Error(`[${chunk.file}] rebuilt sfnt is invalid: ${checksumErrors.join('; ')}`);
  const nameIds = decodeNameTable(sfnt).map((r) => r.nameId);
  if (nameIds.join(',') !== expectedNameIds.join(',')) {
    throw new Error(`[${chunk.file}] name IDs are [${nameIds.join(',')}], expected [${expectedNameIds.join(',')}]`);
  }
  const badRecords = rfnNameRecords(sfnt);
  if (badRecords.length) {
    const desc = badRecords.map((r) => `${r.platformId}/${r.languageId}/${r.nameId}=${JSON.stringify(r.text)}`);
    throw new Error(`[${chunk.file}] Reserved Font Name left in name table: ${desc.join('; ')}`);
  }
  const byteHits = rfnByteHits(sfnt);
  if (byteHits.length) throw new Error(`[${chunk.file}] Reserved Font Name found in font bytes: ${byteHits.join(', ')}`);

  const got = collectUnicodes(sfnt);
  const gotSet = new Set(got);
  const want = new Set(chunk.cps);
  const missing = chunk.cps.filter((cp) => !gotSet.has(cp));
  const extra = got.filter((cp) => !want.has(cp));
  if (missing.length || extra.length) {
    throw new Error(
      `[${chunk.file}] subset cmap mismatch: missing ${formatUnicodeRange(missing) || '-'}; extra ${formatUnicodeRange(extra) || '-'}`
    );
  }
}

function renderCss(chunks, meta) {
  const header = `/*
 * GENERATED by scripts/build-display-font.mjs - do not edit; run \`npm run fonts:display\`.
 *
 * Source font: Smiley Sans ${meta.fontVersion} by atelierAnchor (https://github.com/atelier-anchor/smiley-sans),
 *   via @fontsource/smiley-sans@${meta.packageVersion}.
 * License: SIL Open Font License 1.1, see ../assets/fonts/tm-display-cjk/OFL.txt.
 * Renaming: these files are subsets, i.e. a Modified Version under the OFL. The Reserved Font
 *   Names have been removed; every name table names the family '${FAMILY}'.
 * Coverage: CJK only (U+3000-303F, U+3400-4DBF, U+4E00-9FFF, U+F900-FAFF, U+FF00-FFEF), chunked
 *   by Google Fonts' Noto Sans SC frequency slices; ${meta.cpCount} code points in ${chunks.length} files.
 */
`;
  const blocks = chunks.map(
    (c) => `/* ${c.key} */
@font-face {
  font-family: '${FAMILY}';
  font-style: normal;
  font-weight: 100 900;
  font-display: swap;
  src: url('${CSS_URL_PREFIX}${c.file}.woff2') format('woff2');
  unicode-range: ${formatUnicodeRange(c.cps)};
}
`
  );
  return `${header}\n${blocks.join('\n')}`;
}

function renderLicense(meta) {
  const note = `This directory contains a Modified Version (subsets) of Smiley Sans by atelierAnchor
(https://github.com/atelier-anchor/smiley-sans), generated by frontend/scripts/build-display-font.mjs
from @fontsource/smiley-sans@${meta.packageVersion} (Smiley Sans ${meta.fontVersion}).

As required by the Reserved Font Name clause of the SIL Open Font License 1.1, the Modified Version
is renamed "${FAMILY}": the Reserved Font Names have been removed from the fonts' name tables,
which now name the family "${FAMILY}" (PostScript name "${POSTSCRIPT_NAME}").
The original copyright notice and license follow unchanged.

------------------------------------------------------------------------------------------------

`;
  return note + readFileSync(SOURCE_LICENSE, 'utf8').replace(/\r\n/g, '\n');
}

async function main() {
  const pkg = JSON.parse(readFileSync(join(PKG_DIR, 'package.json'), 'utf8'));
  const fontMeta = JSON.parse(readFileSync(join(PKG_DIR, 'metadata.json'), 'utf8'));
  const meta = { packageVersion: pkg.version, fontVersion: fontMeta.version };

  const sourceWoff2 = readFileSync(SOURCE_WOFF2);
  // wawoff2 returns views into its wasm heap that detach when the heap grows; copy them out.
  const sourceSfnt = (await wawoff2.decompress(sourceWoff2)).slice();
  const allCps = collectUnicodes(sourceSfnt);
  const fontCps = new Set(allCps.filter(isCjk));
  meta.cpCount = fontCps.size;

  const { chunks, overlaps, restCount } = buildChunks(fontCps);
  if (overlaps) console.warn(`Note: ${overlaps} code point(s) appear in more than one slice; first slice wins.`);

  const identity = renamedIdentity(sourceSfnt);
  const hb = await loadSubsetter();
  const source = createSubsetFace(hb, sourceSfnt);
  const subsetChunk = makeChunkSubsetter(hb, source.face);
  let nameRecords;
  try {
    for (const chunk of chunks) {
      const { sfnt: subset, nameIds } = subsetChunk(chunk);
      const sfnt = renameFont(subset, identity);
      const expectedNameIds = [...new Set([...nameIds, ...identity.keys()])].sort((a, b) => a - b);
      assertChunk(chunk, sfnt, expectedNameIds);
      chunk.woff2 = (await wawoff2.compress(sfnt)).slice();
      if (chunk.woff2.length === 0) throw new Error(`[${chunk.file}] woff2 compression produced 0 bytes`);
      nameRecords = decodeNameTable(sfnt);
    }
  } finally {
    source.destroy();
  }

  // Everything succeeded in memory; now replace the outputs.
  mkdirSync(FONT_OUT_DIR, { recursive: true });
  for (const f of readdirSync(FONT_OUT_DIR)) {
    if (f.endsWith('.woff2')) rmSync(join(FONT_OUT_DIR, f));
  }
  for (const chunk of chunks) writeFileSync(join(FONT_OUT_DIR, `${chunk.file}.woff2`), chunk.woff2);
  writeFileSync(join(FONT_OUT_DIR, 'OFL.txt'), renderLicense(meta));
  writeFileSync(CSS_OUT, renderCss(chunks, meta));

  // Summary
  const total = chunks.reduce((n, c) => n + c.woff2.length, 0);
  const largest = chunks.reduce((a, b) => (b.woff2.length > a.woff2.length ? b : a));
  const byCp = new Map();
  for (const c of chunks) for (const cp of c.cps) byCp.set(cp, c);
  const sampleChunks = new Set();
  const uncovered = [];
  for (const ch of SAMPLE) {
    const c = byCp.get(ch.codePointAt(0));
    if (c) sampleChunks.add(c);
    else uncovered.push(ch);
  }
  const sampleBytes = [...sampleChunks].reduce((n, c) => n + c.woff2.length, 0);
  const kb = (n) => `${(n / 1024).toFixed(1)} KiB`;

  console.log(`Source: ${rel(SOURCE_WOFF2)} (${sourceWoff2.length} bytes, ${allCps.length} cmap code points)`);
  console.log(`Kept CJK code points: ${fontCps.size} (${restCount} outside every slice -> rest)`);
  console.log(`Name records (3/1/0x409), last chunk:`);
  for (const r of nameRecords) {
    console.log(`  ${String(r.nameId).padStart(2)}: ${r.text.length > 72 ? `${r.text.slice(0, 69)}...` : r.text}`);
  }
  console.log(`Chunks: ${chunks.length}`);
  console.log(`Total: ${total} bytes (${kb(total)})`);
  console.log(`Largest: ${largest.file}.woff2 ${largest.woff2.length} bytes (${kb(largest.woff2.length)})`);
  console.log(
    `Sample "${SAMPLE}": ${sampleChunks.size} chunk(s), ${sampleBytes} bytes (${kb(sampleBytes)}) ` +
      `[${[...sampleChunks].map((c) => c.file).join(', ')}]` +
      (uncovered.length ? `; not covered: ${uncovered.join('')}` : '')
  );
  console.log(`Wrote ${rel(FONT_OUT_DIR)}/ and ${rel(CSS_OUT)}`);
}

main().catch((err) => {
  console.error(`\nbuild-display-font failed: ${err.message}`);
  process.exit(1);
});
