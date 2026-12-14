'use strict';

/**
 * Kotlin RecruitSolver → TypeScript 差分测试。
 *
 * golden 由 tools/KtSolverDump.java 在 156 人上线数据上生成：
 *   · solver.golden.txt：analyze() 全字段 + match() 成员，按 INPUT 分块；
 *   · solver.extra.golden.txt：额外比对 advice / summaryLine / countText /
 *     render（UTF-8 base64）。
 *
 * 这里用 TypeScript 移植版生成与 KtSolverDump 完全相同的行，逐行严格比较；
 * 每条输入都执行，空行也是合法输入（split(',') 得到 [""]，analyze/match 均为空）。
 */

const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');

const { RecruitSolver, MAX_TAGS } = require('../src/core/recruitSolver.js');

const GOLDEN_DIR = path.join(__dirname, 'golden');
const DATA_FILE = path.join(__dirname, '..', '..', 'data', 'operators.json');

function readText(file) {
  return fs.readFileSync(file, 'utf8');
}

/** 按 '\n' 分行，只去掉文件末尾换行产生的那一个空元素（内容里的空行保留） */
function splitLines(text) {
  const lines = text.split('\n');
  if (lines.length > 0 && lines[lines.length - 1] === '') lines.pop();
  return lines;
}

function loadSolver() {
  const raw = JSON.parse(readText(DATA_FILE));
  assert.ok(raw && Array.isArray(raw.operators), 'operators.json 缺少 operators 数组');
  const ops = raw.operators.map((op) => ({
    name: op.name,
    rarity: op.rarity,
    tags: op.tags.slice(),
  }));
  return new RecruitSolver(ops);
}

const solver = loadSolver();

function b64(s) {
  return Buffer.from(s, 'utf8').toString('base64');
}

function decodeB64(s) {
  assert.match(s, /^[A-Za-z0-9+/]*={0,2}$/, '非法 base64: ' + s);
  const text = Buffer.from(s, 'base64').toString('utf8');
  assert.equal(b64(text), s, 'base64 非规范编码: ' + s);
  return text;
}

/** Java String.compareTo / JS 字符串比较都是 UTF-16 码元序 */
function compareCodeUnits(a, b) {
  if (a < b) return -1;
  if (a > b) return 1;
  return 0;
}

/** KtSolverDump：pool 按星级升序、名字升序，每组以 ';' 结尾 */
function poolText(c) {
  const rarities = Array.from(c.byRarity.keys()).sort((a, b) => a - b);
  let text = '';
  for (const r of rarities) {
    const names = c.byRarity.get(r).slice().sort(compareCodeUnits);
    text += r + ':' + names.join('.') + ';';
  }
  return text;
}

/**
 * 生成与 KtSolverDump 逐字节一致的行。
 * extra=true 时追加 adv/sum/cnt 与 RENDER（均为 UTF-8 base64）。
 */
function generateBlock(input, extra) {
  const tags = input.split(',');
  const combos = solver.analyze(tags, MAX_TAGS);
  const lines = ['INPUT ' + input];

  let match = '  MATCH => ';
  const matched = solver.match(tags);
  for (let i = 0; i < matched.length; i++) {
    if (i > 0) match += ',';
    match += matched[i].name + '(' + matched[i].rarity + ')';
  }
  lines.push(match);

  for (const c of combos) {
    let line = '  COMBO ' + c.tags.join('+');
    line += ' | g=' + c.guaranteed;
    line += ' c=' + c.ceiling;
    line += ' n=' + c.count;
    line += ' t=' + c.minTime;
    line += ' f=' + c.timeFloor;
    line += ' w=' + (c.wastedOnLongRun ? 1 : 0);
    line += ' m=' + (c.supportMech ? 1 : 0);
    line += ' r=' + (c.hasRareTag ? 1 : 0);
    line += ' | pool=' + poolText(c);
    if (extra) {
      line += ' | adv=' + b64(solver.advice(c));
      line += ' sum=' + b64(solver.summaryLine(c));
      line += ' cnt=' + b64(c.countText());
    }
    lines.push(line);
  }

  if (extra) {
    lines.push('  RENDER ' + b64(solver.render(tags, combos, 4)));
  }

  return { tags, combos, lines };
}

/** 按 'INPUT ' 行切块；块内保留所有行（含空行、MATCH、COMBO、RENDER） */
function parseGoldenBlocks(text, goldenName) {
  const lines = splitLines(text);
  const blocks = [];
  let current = null;
  for (const line of lines) {
    if (line.indexOf('INPUT ') === 0) {
      current = { input: line.slice('INPUT '.length), lines: [line] };
      blocks.push(current);
    } else {
      assert.ok(current !== null, goldenName + ' 在首条 INPUT 之前出现内容: ' + line);
      current.lines.push(line);
    }
  }
  return blocks;
}

function clip(text) {
  if (text === undefined) return '<无此行>';
  const LIMIT = 600;
  return text.length <= LIMIT
    ? text
    : text.slice(0, LIMIT) + '…（共 ' + text.length + ' 字符）';
}

/** 逐行严格比较；失败时报第一个差异和前后两行上下文 */
function assertLinesEqual(actualLines, expectedLines, label, input, inputIndex) {
  const max = Math.max(actualLines.length, expectedLines.length);
  for (let i = 0; i < max; i++) {
    if (actualLines[i] === expectedLines[i]) continue;

    const from = Math.max(0, i - 2);
    const to = Math.min(max - 1, i + 2);
    const context = [];
    for (let j = from; j <= to; j++) {
      context.push('    期望[' + (j + 1) + ']: ' + clip(expectedLines[j]));
      context.push('    实际[' + (j + 1) + ']: ' + clip(actualLines[j]));
    }

    assert.fail(
      label +
        ' 第 ' +
        (inputIndex + 1) +
        ' 条输入 ' +
        JSON.stringify(input) +
        ' 在第 ' +
        (i + 1) +
        ' 行出现差异\n' +
        '  期望: ' +
        clip(expectedLines[i]) +
        '\n' +
        '  实际: ' +
        clip(actualLines[i]) +
        '\n' +
        '  上下文:\n' +
        context.join('\n'),
    );
  }
}

test('solver.golden.txt：analyze/match 逐行差分（4492 条）', () => {
  const inputs = splitLines(readText(path.join(GOLDEN_DIR, 'solver.inputs.txt')));
  const blocks = parseGoldenBlocks(
    readText(path.join(GOLDEN_DIR, 'solver.golden.txt')),
    'solver.golden.txt',
  );

  assert.equal(inputs.length, 4492, 'solver.inputs.txt 应有 4492 条输入');
  assert.equal(blocks.length, inputs.length, 'solver.golden.txt 的 INPUT 块数应与输入条数一致');

  let comboTotal = 0;
  let expectedComboTotal = 0;
  for (let i = 0; i < inputs.length; i++) {
    const input = inputs[i];
    const block = blocks[i];

    assert.equal(
      block.input,
      input,
      'solver.golden.txt 第 ' + (i + 1) + ' 条 INPUT 与 solver.inputs.txt 不一致',
    );

    const generated = generateBlock(input, false);
    assertLinesEqual(generated.lines, block.lines, 'solver.golden.txt', input, i);
    comboTotal += generated.combos.length;
    for (const line of block.lines) {
      if (line.indexOf('  COMBO ') === 0) expectedComboTotal++;
    }
  }

  assert.equal(comboTotal, expectedComboTotal, '生成的组合总数与 golden 不一致');
  assert.ok(comboTotal > 0, 'golden 里一个组合都没有，测试无效');
});

test('solver.extra.golden.txt：advice/summaryLine/countText/render 差分（62 条）', () => {
  const inputs = splitLines(readText(path.join(GOLDEN_DIR, 'solver.extra.inputs.txt')));
  const blocks = parseGoldenBlocks(
    readText(path.join(GOLDEN_DIR, 'solver.extra.golden.txt')),
    'solver.extra.golden.txt',
  );

  assert.equal(inputs.length, 62, 'solver.extra.inputs.txt 应有 62 条输入');
  assert.equal(
    blocks.length,
    inputs.length,
    'solver.extra.golden.txt 的 INPUT 块数应与输入条数一致',
  );

  let comboTotal = 0;
  for (let i = 0; i < inputs.length; i++) {
    const input = inputs[i];
    const block = blocks[i];

    assert.equal(
      block.input,
      input,
      'solver.extra.golden.txt 第 ' + (i + 1) + ' 条 INPUT 与 inputs 不一致',
    );

    const generated = generateBlock(input, true);

    // ① 原始行逐行严格比较（INPUT / MATCH / COMBO 含 base64 / RENDER）
    assertLinesEqual(generated.lines, block.lines, 'solver.extra.golden.txt', input, i);

    // ② 解码 golden 的 adv=/sum=/cnt=/RENDER，与 TypeScript 的原始字符串逐条比较
    assert.ok(block.lines.length >= 3, 'extra 块至少应有 INPUT/MATCH/RENDER 三行');
    const renderLine = block.lines[block.lines.length - 1];
    assert.ok(renderLine.indexOf('  RENDER ') === 0, 'extra 块最后一行应为 RENDER');
    const comboLines = block.lines.slice(2, block.lines.length - 1);

    assert.equal(
      comboLines.length,
      generated.combos.length,
      '第 ' + (i + 1) + ' 条输入的组合行数与 TS 不一致',
    );

    const generatedComboLines = generated.lines.slice(2, generated.lines.length - 1);
    for (let j = 0; j < comboLines.length; j++) {
      const goldenLine = comboLines[j];
      const combo = generated.combos[j];
      const marker = ' | adv=';
      const markerPos = goldenLine.indexOf(marker);
      assert.ok(markerPos >= 0, 'extra COMBO 行缺少 adv 字段: ' + goldenLine);

      const goldenPrefix = goldenLine.slice(0, markerPos);
      const tsPrefix = generatedComboLines[j].slice(
        0,
        generatedComboLines[j].indexOf(marker),
      );
      assert.equal(goldenPrefix, tsPrefix, 'extra COMBO 行前缀不一致（第 ' + (j + 1) + ' 个组合）');

      const fields = goldenLine.slice(markerPos + marker.length).split(' ');
      assert.equal(fields.length, 3, 'extra COMBO 行应为 adv/sum/cnt 三个 base64 字段');
      assert.ok(fields[1].indexOf('sum=') === 0, 'extra COMBO 行缺少 sum 字段');
      assert.ok(fields[2].indexOf('cnt=') === 0, 'extra COMBO 行缺少 cnt 字段');

      assert.equal(decodeB64(fields[0]), solver.advice(combo), 'advice 不一致');
      assert.equal(
        decodeB64(fields[1].slice('sum='.length)),
        solver.summaryLine(combo),
        'summaryLine 不一致',
      );
      assert.equal(
        decodeB64(fields[2].slice('cnt='.length)),
        combo.countText(),
        'countText 不一致',
      );
      comboTotal++;
    }

    assert.equal(
      decodeB64(renderLine.slice('  RENDER '.length)),
      solver.render(generated.tags, generated.combos, 4),
      'render 不一致',
    );
  }

  assert.equal(comboTotal, 149, 'solver.extra.golden.txt 应有 149 条 COMBO');
});

// ---------------------------------------------------------------------------
// 合成数据回归：golden 只用真实 156 人数据，覆盖不到下面这些边界。
// ---------------------------------------------------------------------------

test('构造器：名称空白判定对齐 Kotlin isNotBlank（含 U+001C/U+3000/NBSP，不含 U+FEFF）', () => {
  const mk = (name) => new RecruitSolver([{ name: name, rarity: 1, tags: ['输出'] }]);

  assert.throws(() => mk('\u001C'), /干员名为空/, 'U+001C 在 Kotlin 里是空白');
  assert.throws(() => mk('　'), /干员名为空/, 'U+3000 在 Kotlin 里是空白');
  assert.throws(() => mk(' '), /干员名为空/, 'NBSP 在 Kotlin 里是空白');
  assert.doesNotThrow(() => mk('﻿'), 'U+FEFF 在 Kotlin 里不是空白');
});

test('构造器：拒绝非整数星级与非法 tags（Kotlin 静态类型挡住的输入）', () => {
  const mk = (rarity, tags) => new RecruitSolver([{ name: 'X', rarity: rarity, tags: tags }]);

  assert.throws(() => mk(2.5, ['输出']), /星级越界/);
  assert.throws(() => mk('3', ['输出']), /星级越界/);
  assert.throws(() => mk(3, '输出'), /标签不是数组/);
  assert.throws(() => mk(3, [1]), /标签不是字符串/);
});

test('render：多星级支援机械的目标名按星级升序（对齐 Kotlin HashMap<Int> 遍历序）', () => {
  const solver = new RecruitSolver([
    { name: 'B', rarity: 2, tags: ['支援机械'] },
    { name: 'A', rarity: 1, tags: ['支援机械'] },
  ]);
  const tags = ['支援机械'];
  const combos = solver.analyze(tags);
  const out = solver.render(tags, combos, 4);
  assert.ok(out.indexOf('目标A/B') >= 0, '目标名单应为 A/B（1★→2★），实际：\n' + out);
});
