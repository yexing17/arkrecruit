'use strict';

/**
 * Kotlin TagCorrector → TypeScript 差分测试。
 *
 * golden 由 tools/KtCorrectorDump.java 生成（tags.json 的完整标签表 + ocrAliases）：
 *   首行：AMBIGUOUS 歧义短标签（Kotlin LinkedHashSet 顺序）
 *   其后每条输入一行：
 *     IN= / norm= / plaus= / exact= / hasExact= / extract=
 *
 * 输入里的 ⏎ 是换行转义；空行是合法输入（481 条全部执行，不跳过）。
 * 这里用 TypeScript 移植版生成与 KtCorrectorDump 逐字节相同的行并严格比较。
 */

const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');

const { TagCorrector } = require('../src/core/tagCorrector.js');

const GOLDEN_DIR = path.join(__dirname, 'golden');
const DATA_FILE = path.join(__dirname, '..', '..', 'data', 'tags.json');

function readText(file) {
  return fs.readFileSync(file, 'utf8');
}

/** 按 '\n' 分行，只去掉文件末尾换行产生的那一个空元素（内容里的空行保留） */
function splitLines(text) {
  const lines = text.split('\n');
  if (lines.length > 0 && lines[lines.length - 1] === '') lines.pop();
  return lines;
}

function loadTags() {
  const raw = JSON.parse(readText(DATA_FILE));
  assert.ok(raw && Array.isArray(raw.validTags), 'tags.json 缺少 validTags 数组');
  assert.ok(
    raw.ocrAliases && typeof raw.ocrAliases === 'object',
    'tags.json 缺少 ocrAliases 对象',
  );
  return raw;
}

function buildAliasMap(tags) {
  const aliases = new Map();
  for (const tag of Object.keys(tags.ocrAliases)) {
    const forms = tags.ocrAliases[tag];
    assert.ok(Array.isArray(forms), 'ocrAliases[' + tag + '] 不是数组');
    aliases.set(tag, forms.slice());
  }
  return aliases;
}

/** KtCorrectorDump 的输入行 → 输出行 */
function dumpLine(corrector, inputLine) {
  // Java String.replace("⏎", "\n") 替换全部出现
  const raw = inputLine.split('⏎').join('\n');
  const norm = corrector.normalize(raw);
  const plaus = corrector.plausibleTags(raw);
  const exact = corrector.isExactTag(raw);
  const exactTags = [];
  for (const tag of corrector.validTags) {
    if (corrector.hasExactLine(raw, tag)) exactTags.push(tag);
  }
  const extract = corrector.extractTagsFromWholeText(raw);
  // Java 字符串拼接 null 会输出 "null"
  return (
    'IN=' +
    inputLine +
    ' | norm=' +
    (norm === null ? 'null' : norm) +
    ' | plaus=' +
    plaus.join('/') +
    ' | exact=' +
    (exact ? 'true' : 'false') +
    ' | hasExact=' +
    exactTags.join(',') +
    ' | extract=' +
    extract.join('/')
  );
}

function clip(text) {
  if (text === undefined) return '<无此行>';
  const LIMIT = 800;
  return text.length <= LIMIT
    ? text
    : text.slice(0, LIMIT) + '…（共 ' + text.length + ' 字符）';
}

function assertSameLine(actual, expected, input, inputIndex) {
  if (actual === expected) return;
  assert.fail(
    'corrector.golden.txt 第 ' +
      (inputIndex + 1) +
      ' 条输入 ' +
      JSON.stringify(input) +
      ' 不一致\n' +
      '  期望: ' +
      clip(expected) +
      '\n' +
      '  实际: ' +
      clip(actual),
  );
}

test('corrector.golden.txt：纠错器全接口逐行差分（481 条）', () => {
  const tags = loadTags();
  const corrector = new TagCorrector(tags.validTags.slice(), tags.ocrAliases);

  const inputs = splitLines(readText(path.join(GOLDEN_DIR, 'corrector.inputs.txt')));
  const goldenLines = splitLines(
    readText(path.join(GOLDEN_DIR, 'corrector.golden.txt')),
  );

  assert.equal(inputs.length, 481, 'corrector.inputs.txt 应有 481 条输入');
  assert.equal(
    goldenLines.length,
    inputs.length + 1,
    'corrector.golden.txt 应为 1 行 AMBIGUOUS + 481 行结果',
  );
  assert.ok(
    inputs.indexOf('') >= 0,
    'corrector.inputs.txt 应包含空行输入（空行是合法输入）',
  );

  // 首行 AMBIGUOUS：顺序必须与 Kotlin LinkedHashSet 一致
  assert.equal(
    goldenLines[0],
    'AMBIGUOUS ' + corrector.ambiguousShortTags.join(','),
    'AMBIGUOUS 行不一致',
  );

  let executed = 0;
  for (let i = 0; i < inputs.length; i++) {
    const actual = dumpLine(corrector, inputs[i]);
    assertSameLine(actual, goldenLines[i + 1], inputs[i], i);
    executed++;
  }

  // 全部执行、不跳过空行
  assert.equal(executed, 481, '必须执行全部 481 条输入（含空行）');
  assert.equal(
    goldenLines.length - 1,
    executed,
    'golden 结果行数应与执行条数一致',
  );
});

test('默认 validTags 与 Kotlin DEFAULT_VALID_TAGS / tags.json 一致（29 个，顺序一致）', () => {
  const tags = loadTags();
  const corrector = new TagCorrector();
  assert.deepEqual(corrector.validTags, tags.validTags);
  assert.equal(corrector.validTags.length, 29);
});

test('构造器 aliases 同时支持 tags.json 对象与 Map（结果一致）', () => {
  const tags = loadTags();
  const viaRecord = new TagCorrector(tags.validTags.slice(), tags.ocrAliases);
  const viaMap = new TagCorrector(tags.validTags.slice(), buildAliasMap(tags));

  assert.equal(
    viaMap.ambiguousShortTags.join(','),
    viaRecord.ambiguousShortTags.join(','),
    'Map 与对象两种 aliases 的 ambiguousShortTags 不一致',
  );

  const inputs = splitLines(readText(path.join(GOLDEN_DIR, 'corrector.inputs.txt')));
  for (let i = 0; i < inputs.length; i++) {
    assert.equal(
      dumpLine(viaMap, inputs[i]),
      dumpLine(viaRecord, inputs[i]),
      'Map 与对象两种 aliases 在第 ' + (i + 1) + ' 条输入上不一致',
    );
  }
});

test('别名规则⓪真实生效：近似规则还原不了的形态 + 别名优先于完全相等', () => {
  // 「甲乙丙」与「近战位」没有任何可被①–⑦利用的相似性，只有别名表能命中
  const viaAlias = new TagCorrector(['近战位'], { '近战位': ['甲乙丙'] });
  assert.equal(viaAlias.normalize('甲乙丙'), '近战位');
  assert.equal(viaAlias.normalize('\u00A0甲乙丙\u00A0'), '近战位', 'NBSP 清洗后仍应命中别名');

  // ⓪ 先于 ①：别名表可以把一个合法标签改判到另一个标签
  const priority = new TagCorrector(['支援', '近战位'], { '近战位': ['支援'] });
  assert.equal(priority.normalize('支援'), '近战位');

  // 同一输入在无别名时必须落空，证明上面的通过不是其他规则兜出来的
  const noAlias = new TagCorrector(['近战位']);
  assert.equal(noAlias.normalize('甲乙丙'), null);
});

test('Java/Kotlin 空白陷阱：清洗 ASCII 空白 + NBSP，非空行判据 code > 0x20', () => {
  const corrector = new TagCorrector();

  // Kotlin 清洗类是 [\s\u00A0]：ASCII 空白与 NBSP 都会被剥掉，U+3000 不会
  assert.equal(corrector.isExactTag('近卫\u00A0干员'), true, 'U+00A0 应被清洗');
  assert.equal(corrector.hasExactLine('近卫\u00A0干员', '近卫干员'), true);
  assert.deepEqual(corrector.plausibleTags('辅助\u00A0'), ['辅助干员']);
  assert.equal(corrector.normalize('\u00A0支援机槭\u00A0'), '支援机械');
  assert.equal(corrector.isExactTag('近卫\u3000干员'), false, 'U+3000 不应被清洗');
  assert.equal(corrector.hasExactLine('近卫\u3000干员', '近卫干员'), false);
  assert.deepEqual(corrector.plausibleTags('辅助\u3000'), [], 'U+3000 不应被清洗');

  // 非空行 = 行内存在 code > 0x20；U+000E 不算非空，因此两行只算 1 行非空，
  // normalizeOne 拿到整串（U+000E 不被清洗），规则③ 命中「支援」。
  // 若误用 isBlank()，会按行匹配得到「支援机械」。
  assert.equal(corrector.normalize('\u000E\n支援机槭'), '支援');
  // 对照：真正的非空两行会逐行匹配，别名生效
  assert.equal(corrector.normalize('近卫干员\n支援机槭'), '近卫干员');
  assert.equal(corrector.normalize('\n支援机槭'), '支援机械');
});
