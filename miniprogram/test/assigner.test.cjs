'use strict';

/**
 * TagAssigner 移植测试（对照 core/src/main/kotlin/com/arkrecruit/core/TagAssigner.kt）。
 *
 * 铁律：绝不为了凑满 5 个而编造 —— 候选全被占的槽位宁可放弃，
 * 也不能返回重复标签或 input 之外的标签。
 */

const test = require('node:test');
const assert = require('node:assert/strict');

const { TagAssigner } = require('../src/core/index.js');

test('5 个槽位分配到互不相同的标签', () => {
  const candidates = [
    ['输出', '近战位'],
    ['近战位', '生存'],
    ['生存', '输出'],
    ['群攻', '输出'],
    ['群攻', '减速'],
  ];
  const result = TagAssigner.assign(candidates);

  assert.deepEqual(result, ['输出', '近战位', '生存', '群攻', '减速']);
  assert.equal(result.length, 5);
  assert.equal(new Set(result).size, 5);
  // 全部来自输入候选，没有编造
  for (const tag of result) {
    assert.ok(candidates.some((c) => c.includes(tag)), '凭空出现标签: ' + tag);
  }
});

test('候选冲突时返回少于槽位数且不重复（宁缺毋滥）', () => {
  // 5 个槽位只有 2 个候选标签可用
  const candidates = [
    ['输出'],
    ['输出'],
    ['近战位'],
    ['输出', '近战位'],
    ['输出', '近战位'],
  ];
  const result = TagAssigner.assign(candidates);

  assert.deepEqual(result, ['输出', '近战位']);
  assert.ok(result.length < candidates.length);
  assert.equal(new Set(result).size, result.length);
});

test('所有槽位共用一个候选时只返回 1 个，不硬塞凑满', () => {
  const candidates = [['输出'], ['输出'], ['输出'], ['输出'], ['输出']];
  const result = TagAssigner.assign(candidates);

  assert.deepEqual(result, ['输出']);
  assert.equal(result.length, 1);
});

test('空输入返回空结果', () => {
  assert.deepEqual(TagAssigner.assign([]), []);
  assert.deepEqual(TagAssigner.assign([[], [], []]), []);
});

test('槽位内部重复候选被去重（已占用后跳过）', () => {
  const result = TagAssigner.assign([
    ['输出', '输出'],
    ['输出', '近战位'],
  ]);
  assert.deepEqual(result, ['输出', '近战位']);
});

test('maxRounds 限制轮数：0 轮不分配，1 轮与默认一致', () => {
  const candidates = [
    ['甲', '乙'],
    ['乙', '甲'],
  ];
  assert.deepEqual(TagAssigner.assign(candidates, 0), []);
  assert.deepEqual(TagAssigner.assign(candidates, -1), []);
  assert.deepEqual(TagAssigner.assign(candidates, 1), ['甲', '乙']);
  assert.deepEqual(TagAssigner.assign(candidates), ['甲', '乙']);
  assert.deepEqual(TagAssigner.assign(candidates, 31), ['甲', '乙']);
});

test('返回顺序 = 首次占用顺序，按槽位轮转而非候选列表排序', () => {
  const result = TagAssigner.assign([
    ['甲', '乙'],
    ['甲', '丙'],
    ['乙', '丙'],
  ]);
  // 槽 0 先占「甲」；槽 1 的「甲」已被占用，顺延到「丙」；槽 2 拿「乙」
  assert.deepEqual(result, ['甲', '丙', '乙']);
});

test('后续槽位被占用时顺延到自己的下一个候选', () => {
  const result = TagAssigner.assign([
    ['近战位'],
    ['近战位', '输出'],
    ['近战位', '输出', '群攻'],
  ]);
  assert.deepEqual(result, ['近战位', '输出', '群攻']);
});
