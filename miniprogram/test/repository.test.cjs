'use strict';

/**
 * OperatorRepository 移植测试（对照 core/src/main/kotlin/com/arkrecruit/core/OperatorRepository.kt）。
 *
 * 用仓库根目录 data/ 下的真实 JSON 验证：
 *   · 156 名干员 / 29 个合法标签；
 *   · 坏数据逐项被 DataError 拒绝；
 *   · loadSolver(validTags) 拒绝未知标签；
 *   · loadFromModules（小程序数据模块入口）与 loadSolver 结果一致。
 */

const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');

const {
  DataError,
  SUPPORTED_DATA_VERSION,
  parseOperators,
  parseTags,
  loadSolver,
  loadCorrector,
  loadFromModules,
  createRuntime,
  RecruitSolver,
  TagCorrector,
} = require('../src/core/index.js');

const DATA_DIR = path.join(__dirname, '..', '..', 'data');
const OPERATORS_FILE = path.join(DATA_DIR, 'operators.json');
const TAGS_FILE = path.join(DATA_DIR, 'tags.json');

const operatorsText = fs.readFileSync(OPERATORS_FILE, 'utf8');
const tagsText = fs.readFileSync(TAGS_FILE, 'utf8');
const operatorsRaw = JSON.parse(operatorsText);
const tagsRaw = JSON.parse(tagsText);

function clone(value) {
  return JSON.parse(JSON.stringify(value));
}

function opsTextWith(mutator) {
  const file = clone(operatorsRaw);
  mutator(file);
  return JSON.stringify(file);
}

function tagsTextWith(mutator) {
  const file = clone(tagsRaw);
  mutator(file);
  return JSON.stringify(file);
}

function assertDataError(fn, pattern) {
  assert.throws(fn, (err) => {
    assert.ok(err instanceof DataError, '应抛 DataError，实际: ' + err);
    if (pattern !== undefined) assert.match(err.message, pattern);
    return true;
  });
}

test('真实数据：156 名干员 / 29 个合法标签', () => {
  const operators = parseOperators(operatorsText);
  const tags = parseTags(tagsText);

  assert.equal(operators.operators.length, 156);
  assert.equal(tags.validTags.length, 29);
  assert.equal(operators.version, 1);
  assert.equal(tags.version, 1);
  // 缺省值补齐与 Kotlin 一致
  assert.equal(operators.server, 'cn');
  assert.equal(tags.server, 'cn');
  assert.ok(operators.updatedAt.length > 0);
});

test('真实数据：loadSolver / loadCorrector 可构造', () => {
  const solver = loadSolver(operatorsText, tagsRaw.validTags);
  const corrector = loadCorrector(tagsText);

  assert.ok(solver instanceof RecruitSolver);
  assert.ok(corrector instanceof TagCorrector);
  assert.equal(solver.ops.length, 156);
  assert.equal(solver.allTags.size, 29);
  assert.equal(corrector.validTags.length, 29);
  assert.equal(corrector.normalize('支援机槭'), '支援机械');
});

test('坏数据：JSON 本身无法解析', () => {
  assertDataError(() => parseOperators('{"version": 1,'), /解析失败/);
  assertDataError(() => parseTags('not json at all'), /解析失败/);
});

test('坏数据：结构错误（顶层不是对象 / operators 缺失或类型错）', () => {
  assertDataError(() => parseOperators(JSON.stringify([])), /解析失败/);
  assertDataError(
    () => parseOperators(JSON.stringify({ version: 1 })),
    /解析失败/,
  );
  assertDataError(
    () =>
      parseOperators(
        JSON.stringify({
          version: 1,
          operators: [{ name: '甲', rarity: '1', tags: ['输出'] }],
        }),
      ),
    /解析失败/,
  );
  assertDataError(
    () => parseTags(JSON.stringify({ version: 1 })),
    /解析失败/,
  );
  assertDataError(
    () => parseTags(JSON.stringify({ version: 1, validTags: '输出' })),
    /解析失败/,
  );
});

test('坏数据：重名', () => {
  const text = opsTextWith((file) => {
    file.operators[1].name = file.operators[0].name;
  });
  assertDataError(() => parseOperators(text), /干员名重复/);
});

test('坏数据：rarity 7（越界）', () => {
  const text = opsTextWith((file) => {
    file.operators[0].rarity = 7;
  });
  assertDataError(() => parseOperators(text), /星级越界/);
});

test('坏数据：空标签列表', () => {
  const text = opsTextWith((file) => {
    file.operators[0].tags = [];
  });
  assertDataError(() => parseOperators(text), /没有标签/);
});

test('坏数据：version 2（高于支持版本）', () => {
  const text = opsTextWith((file) => {
    file.version = SUPPORTED_DATA_VERSION + 1;
  });
  assertDataError(() => parseOperators(text), /数据版本 2/);
});

test('坏数据：干员总数少于 100', () => {
  const text = opsTextWith((file) => {
    file.operators = file.operators.slice(0, 99);
  });
  assertDataError(() => parseOperators(text), /过少/);
});

test('坏数据：validTags 为空', () => {
  const text = tagsTextWith((file) => {
    file.validTags = [];
  });
  assertDataError(() => parseTags(text), /合法标签为空/);
});

test('loadSolver(validTags) 拒绝干员数据里的未知标签', () => {
  const text = opsTextWith((file) => {
    file.operators[0].tags.push('未知标签甲');
  });

  assertDataError(
    () => loadSolver(text, tagsRaw.validTags),
    /\[未知标签甲\]/,
  );
  // 不传 validTags 时不检查未知标签（与 Kotlin 一致）
  const lenient = loadSolver(text);
  assert.ok(lenient.isKnownTag('未知标签甲'));
});

test('loadFromModules 与 loadSolver 结果一致', () => {
  const fromModules = loadFromModules(operatorsRaw, tagsRaw);
  const fromText = loadSolver(operatorsText, tagsRaw.validTags);

  assert.deepEqual(fromModules.solver.ops, fromText.ops);
  assert.deepEqual(
    Array.from(fromModules.solver.allTags).sort(),
    Array.from(fromText.allTags).sort(),
  );

  const inputs = [
    ['输出', '近战位'],
    ['资深干员'],
    ['支援机械'],
    ['治疗', '远程位', '减速'],
    [],
  ];
  function snapshot(c) {
    return {
      tags: c.tags.slice(),
      guaranteed: c.guaranteed,
      ceiling: c.ceiling,
      count: c.count,
      byRarity: Array.from(c.byRarity.entries())
        .sort((a, b) => a[0] - b[0])
        .map((entry) => [entry[0], entry[1].slice()]),
      hasRareTag: c.hasRareTag,
      wastedOnLongRun: c.wastedOnLongRun,
      supportMech: c.supportMech,
      minTime: c.minTime,
      timeFloor: c.timeFloor,
    };
  }
  for (const input of inputs) {
    assert.deepEqual(
      fromModules.solver.analyze(input).map(snapshot),
      fromText.analyze(input).map(snapshot),
      'analyze 不一致: ' + input.join('+'),
    );
    assert.deepEqual(
      fromModules.solver.match(input).map((op) => op.name),
      fromText.match(input).map((op) => op.name),
    );
  }

  assert.deepEqual(
    fromModules.corrector.validTags,
    loadCorrector(tagsText).validTags,
  );
  assert.equal(fromModules.corrector.normalize('支援机槭'), '支援机械');
});

test('loadFromModules：dataInfo 摘要', () => {
  const runtime = loadFromModules(operatorsRaw, tagsRaw);

  assert.equal(runtime.dataInfo.operatorCount, 156);
  assert.equal(runtime.dataInfo.validTagCount, 29);
  assert.equal(runtime.dataInfo.updatedAt, operatorsRaw.updatedAt);
  assert.equal(runtime.dataInfo.version, 1);
  assert.equal(runtime.dataInfo.server, 'cn');
  assert.ok(runtime.solver instanceof RecruitSolver);
  assert.ok(runtime.corrector instanceof TagCorrector);

  // createRuntime 就是 loadFromModules 的别名
  assert.equal(createRuntime, loadFromModules);
  const viaCreate = createRuntime(operatorsRaw, tagsRaw);
  assert.deepEqual(viaCreate.dataInfo, runtime.dataInfo);
});

test('loadFromModules：复用同一套校验（坏数据同样抛 DataError）', () => {
  const duplicate = clone(operatorsRaw);
  duplicate.operators[1].name = duplicate.operators[0].name;
  assertDataError(() => loadFromModules(duplicate, tagsRaw), /干员名重复/);

  const badTags = clone(tagsRaw);
  badTags.validTags = [];
  assertDataError(
    () => loadFromModules(operatorsRaw, badTags),
    /合法标签为空/,
  );

  const unknown = clone(operatorsRaw);
  unknown.operators[0].tags.push('未知标签乙');
  assertDataError(
    () => loadFromModules(unknown, tagsRaw),
    /\[未知标签乙\]/,
  );
});
