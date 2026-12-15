'use strict';

/**
 * src/ui/logic.js 的纯逻辑测试（node:test，无小程序运行时）。
 *
 * 覆盖产品约束：手动最多 5 标签、重复点击取消、29 标签分组、组合分类、
 * 结果视图模型（干员名默认隐藏）、时长参考与数据信息格式化。
 */

const test = require('node:test');
const assert = require('node:assert/strict');

const {
  MAX_SELECTED,
  groupTags,
  toggleTag,
  classifyCombos,
  toComboView,
  quickVerdict,
  verdictView,
  groupCombosByRarity,
  comboCondition,
  durationRows,
  formatDataInfo,
} = require('../src/ui/logic.js');

const tagsModule = require('../src/data/tags.js');
const { DEFAULT_VALID_TAGS, createRuntime } = require('../src/core/index.js');

/** 构造与 core Combo 同形状的纯对象（不依赖类实例） */
function plainCombo(overrides) {
  const base = {
    tags: ['近战位', '输出'],
    guaranteed: 4,
    ceiling: 5,
    count: 3,
    minTime: '7:40',
    timeFloor: 3,
    supportMech: false,
    wastedOnLongRun: false,
    hasRareTag: false,
    byRarity: new Map([
      [5, ['A', 'B']],
      [4, ['C']],
    ]),
  };
  if (!overrides) return base;
  const merged = {};
  const keys = Object.keys(base);
  for (let i = 0; i < keys.length; i++) merged[keys[i]] = base[keys[i]];
  const overKeys = Object.keys(overrides);
  for (let i = 0; i < overKeys.length; i++) {
    merged[overKeys[i]] = overrides[overKeys[i]];
  }
  return merged;
}

/* ------------------------------------------------------------------ */
/* toggleTag                                                           */
/* ------------------------------------------------------------------ */

test('toggleTag：添加标签返回新数组，原数组不变', () => {
  const input = [];
  const result = toggleTag(input, '输出');

  assert.deepEqual(result, { selected: ['输出'], ok: true, reason: 'added' });
  assert.notStrictEqual(result.selected, input);
  assert.deepEqual(input, []);
});

test('toggleTag：重复点击取消，返回新数组且原数组不变', () => {
  const input = ['输出', '近战位'];
  const result = toggleTag(input, '输出');

  assert.deepEqual(result.selected, ['近战位']);
  assert.equal(result.ok, true);
  assert.equal(result.reason, 'removed');
  assert.notStrictEqual(result.selected, input);
  assert.deepEqual(input, ['输出', '近战位']);
});

test('toggleTag：第 6 个标签被拒绝（默认上限 5）', () => {
  const input = ['近卫干员', '狙击干员', '重装干员', '医疗干员', '辅助干员'];
  const result = toggleTag(input, '术师干员');

  assert.equal(result.ok, false);
  assert.equal(result.reason, 'limit');
  assert.deepEqual(result.selected, input);
  assert.notStrictEqual(result.selected, input);
  assert.equal(result.selected.length, 5);
  // 传进来的数组绝不能被改
  assert.deepEqual(input, [
    '近卫干员',
    '狙击干员',
    '重装干员',
    '医疗干员',
    '辅助干员',
  ]);
});

test('toggleTag：自定义上限生效', () => {
  const result = toggleTag(['输出', '生存'], '群攻', 2);
  assert.equal(result.ok, false);
  assert.equal(result.reason, 'limit');
  assert.deepEqual(result.selected, ['输出', '生存']);
});

test('toggleTag：输入去重，重复项不会占两个名额', () => {
  const input = ['输出', '输出', '近战位'];
  const result = toggleTag(input, '生存');

  assert.deepEqual(result.selected, ['输出', '近战位', '生存']);
  assert.deepEqual(input, ['输出', '输出', '近战位']);
});

test('toggleTag：取消重复项会清掉所有重复副本', () => {
  const input = ['输出', '输出', '近战位'];
  const result = toggleTag(input, '输出');

  assert.deepEqual(result.selected, ['近战位']);
  assert.equal(result.reason, 'removed');
});

test('toggleTag：空输入/空标签安全处理', () => {
  assert.deepEqual(toggleTag([], ''), {
    selected: [],
    ok: false,
    reason: 'empty',
  });
  assert.deepEqual(toggleTag(null, undefined), {
    selected: [],
    ok: false,
    reason: 'empty',
  });
  assert.deepEqual(toggleTag(undefined, '远程位'), {
    selected: ['远程位'],
    ok: true,
    reason: 'added',
  });
});

/* ------------------------------------------------------------------ */
/* groupTags                                                           */
/* ------------------------------------------------------------------ */

test('groupTags：29 个合法标签全部覆盖且分组正确', () => {
  const groups = groupTags(tagsModule.validTags);

  assert.deepEqual(
    groups.map((g) => g.key),
    ['seniority', 'class', 'position', 'trait'],
  );
  assert.deepEqual(
    groups.map((g) => g.title),
    ['资历', '职业', '位置', '特性'],
  );
  for (const group of groups) {
    assert.equal(typeof group.en, 'string');
    assert.ok(group.en.length > 0, '英文标识不能为空');
  }

  const byKey = {};
  const flat = [];
  for (const group of groups) {
    byKey[group.key] = group.tags;
    for (const tag of group.tags) flat.push(tag);
  }

  assert.equal(flat.length, 29);
  assert.equal(new Set(flat).size, 29);
  assert.deepEqual(flat.slice().sort(), tagsModule.validTags.slice().sort());

  assert.deepEqual(byKey.seniority, ['新手', '资深干员', '高级资深干员']);
  assert.deepEqual(byKey.position, ['近战位', '远程位']);
  assert.equal(byKey.class.length, 8);
  assert.equal(byKey.trait.length, 16);

  assert.ok(byKey.class.indexOf('近卫干员') >= 0);
  assert.ok(byKey.class.indexOf('术师干员') >= 0);
  assert.ok(byKey.trait.indexOf('支援机械') >= 0);
  assert.ok(byKey.trait.indexOf('快速复活') >= 0);
  assert.ok(byKey.trait.indexOf('费用回复') >= 0);
  assert.ok(byKey.seniority.indexOf('高级资深干员') >= 0);
});

test('groupTags：未知标签归「其他」，且组内保持输入顺序', () => {
  const groups = groupTags(['未知甲', '输出', '未知乙', '近战位']);
  const byKey = {};
  for (const group of groups) byKey[group.key] = group;

  assert.deepEqual(
    groups.map((g) => g.key),
    ['position', 'trait', 'other'],
  );
  assert.deepEqual(byKey.other.title, '其他');
  assert.deepEqual(byKey.other.tags, ['未知甲', '未知乙']);
});

test('groupTags：空输入与重复标签', () => {
  assert.deepEqual(groupTags([]), []);
  assert.deepEqual(groupTags(null), []);

  const groups = groupTags(['输出', '输出', '输出']);
  assert.equal(groups.length, 1);
  assert.equal(groups[0].key, 'trait');
  assert.deepEqual(groups[0].tags, ['输出']);
});

/* ------------------------------------------------------------------ */
/* classifyCombos                                                      */
/* ------------------------------------------------------------------ */

test('classifyCombos：四类归属与组内顺序和 solver 输入一致', () => {
  const senior = {
    id: 'senior',
    tags: ['资深干员'],
    guaranteed: 5,
    supportMech: false,
    wastedOnLongRun: false,
  };
  const good4a = {
    id: 'good4a',
    tags: ['爆发'],
    guaranteed: 4,
    supportMech: false,
    wastedOnLongRun: false,
  };
  const mech = {
    id: 'mech',
    tags: ['支援机械'],
    guaranteed: 1,
    supportMech: true,
    wastedOnLongRun: true,
  };
  const wasted = {
    id: 'wasted',
    tags: ['新手'],
    guaranteed: 2,
    supportMech: false,
    wastedOnLongRun: true,
  };
  const bad3 = {
    id: 'bad3',
    tags: ['输出'],
    guaranteed: 3,
    supportMech: false,
    wastedOnLongRun: false,
  };
  const good4b = {
    id: 'good4b',
    tags: ['控场'],
    guaranteed: 4,
    supportMech: false,
    wastedOnLongRun: false,
  };

  const input = [senior, good4a, mech, wasted, bad3, good4b];
  const result = classifyCombos(input, 4);

  assert.deepEqual(result.good.map((c) => c.id), [
    'senior',
    'good4a',
    'good4b',
  ]);
  assert.deepEqual(result.mech.map((c) => c.id), ['mech']);
  assert.deepEqual(result.wasted.map((c) => c.id), ['wasted']);
  assert.deepEqual(result.bad.map((c) => c.id), ['bad3']);

  // 分类只引用原对象，不复制、不重排
  assert.strictEqual(result.good[0], senior);
  assert.strictEqual(result.mech[0], mech);
  assert.strictEqual(result.wasted[0], wasted);
  assert.strictEqual(result.bad[0], bad3);
});

test('classifyCombos：支援机械优先于 wasted，minGood 可调', () => {
  const mechHigh = {
    id: 'mechHigh',
    guaranteed: 5,
    supportMech: true,
    wastedOnLongRun: true,
  };
  const result = classifyCombos([mechHigh], 1);
  assert.equal(result.mech.length, 1);
  assert.equal(result.wasted.length, 0);
  assert.equal(result.good.length, 0);

  const n5 = { id: 'n5', guaranteed: 5, supportMech: false, wastedOnLongRun: false };
  const n4 = { id: 'n4', guaranteed: 4, supportMech: false, wastedOnLongRun: false };
  const n3 = { id: 'n3', guaranteed: 3, supportMech: false, wastedOnLongRun: false };
  const strict = classifyCombos([n5, n4, n3], 5);
  assert.deepEqual(strict.good.map((c) => c.id), ['n5']);
  assert.deepEqual(strict.bad.map((c) => c.id), ['n4', 'n3']);

  const relaxed = classifyCombos([n5, n4, n3], 3);
  assert.deepEqual(relaxed.good.map((c) => c.id), ['n5', 'n4', 'n3']);
  assert.equal(relaxed.bad.length, 0);
});

test('classifyCombos：空输入与非数组输入', () => {
  assert.deepEqual(classifyCombos([]), {
    good: [],
    mech: [],
    wasted: [],
    bad: [],
  });
  assert.deepEqual(classifyCombos(null), {
    good: [],
    mech: [],
    wasted: [],
    bad: [],
  });
});

/* ------------------------------------------------------------------ */
/* toComboView                                                         */
/* ------------------------------------------------------------------ */

test('toComboView：showNames=false 时干员名隐藏，摘要字段完整', () => {
  const combo = plainCombo();
  const view = toComboView(combo, false);

  assert.equal(view.tagsText, '近战位 + 输出');
  assert.equal(view.time, '7:40');
  assert.equal(view.guaranteed, 4);
  assert.equal(view.ceiling, 5);
  assert.equal(view.timeFloor, 3);
  assert.equal(view.guaranteedStar, '4★');
  assert.equal(view.ceilingStar, '5★');
  assert.equal(view.floorStar, '3★');

  assert.equal(view.seniorLock, false);
  assert.equal(view.supportMech, false);
  assert.equal(view.wastedOnLongRun, false);
  assert.equal(view.showRisk, true);
  assert.equal(view.statusTone, 'risk');
  assert.ok(view.statusText.indexOf('稳出 3★') >= 0);
  assert.ok(view.statusText.indexOf('标签未被划才有 4★') >= 0);

  assert.equal(view.countText, '3 人');
  assert.equal(view.showNames, false);
  assert.deepEqual(view.members, []);
  assert.deepEqual(view.memberGroups, []);
  assert.equal(view.membersText, '');

  assert.equal(
    view.summary,
    '近战位 + 输出  7:40  稳出3★，标签未被划才有4★  共3 人',
  );
});

test('toComboView：showNames=true 时按星级从高到低给出成员', () => {
  const combo = plainCombo();
  const view = toComboView(combo, true);

  assert.equal(view.showNames, true);
  assert.deepEqual(view.members, ['A', 'B', 'C']);
  assert.equal(view.membersText, 'A、B、C');
  assert.equal(view.memberGroups.length, 2);

  assert.equal(view.memberGroups[0].rarity, 5);
  assert.equal(view.memberGroups[0].star, '5★');
  assert.deepEqual(view.memberGroups[0].names, ['A', 'B']);
  assert.equal(view.memberGroups[0].namesText, 'A、B');

  assert.equal(view.memberGroups[1].rarity, 4);
  assert.equal(view.memberGroups[1].star, '4★');
  assert.deepEqual(view.memberGroups[1].names, ['C']);

  // 隐藏视图不受影响，且成员数组是副本
  const hidden = toComboView(combo, false);
  assert.deepEqual(hidden.members, []);
  view.members.push('MUTATED');
  assert.deepEqual(combo.byRarity.get(5), ['A', 'B']);
});

test('toComboView：资深锁定显示「必得」而非「未划才有」', () => {
  const combo = plainCombo({
    tags: ['高级资深干员'],
    guaranteed: 6,
    ceiling: 6,
    count: 1,
    minTime: '9:00',
    timeFloor: 3,
    hasRareTag: true,
    byRarity: new Map([[6, ['S']]]),
  });
  const view = toComboView(combo, false);

  assert.equal(view.seniorLock, true);
  assert.equal(view.showRisk, false);
  assert.equal(view.statusTone, 'senior');
  assert.ok(view.statusText.indexOf('必得 6★') >= 0);
  assert.equal(view.summary, '高级资深干员  9:00  必得6★  共1 人');
  assert.ok(view.summary.indexOf('未划才有') < 0);
});

test('toComboView：稳出（timeFloor 覆盖必出星级）不显示风险高星', () => {
  const combo = plainCombo({
    tags: ['输出'],
    guaranteed: 3,
    ceiling: 5,
    count: 55,
    byRarity: new Map([
      [5, ['X']],
      [4, ['Y']],
      [3, ['Z']],
    ]),
  });
  const view = toComboView(combo, false);

  assert.equal(view.showRisk, false);
  assert.equal(view.statusTone, 'stable');
  assert.equal(view.summary, '输出  7:40  稳出3★  共55 人');
});

test('toComboView：长时长无用组合的人数文案与状态', () => {
  const combo = plainCombo({
    tags: ['新手'],
    guaranteed: 2,
    ceiling: 2,
    count: 2,
    minTime: '4:00',
    timeFloor: 2,
    wastedOnLongRun: true,
    byRarity: new Map([[2, ['X', 'Y']]]),
  });
  const view = toComboView(combo, false);

  assert.equal(view.wastedOnLongRun, true);
  assert.equal(view.statusTone, 'wasted');
  assert.ok(view.statusText.indexOf('长时长无用') >= 0);
  assert.equal(view.countText, '2 人（仅2★）');
  assert.equal(view.summary, '新手  4:00  稳出2★  共2 人（仅2★）');
});

/* ------------------------------------------------------------------ */
/* durationRows / formatDataInfo                                       */
/* ------------------------------------------------------------------ */

test('durationRows：非空且包含 7:40 / 9:00', () => {
  const rows = durationRows();

  assert.ok(Array.isArray(rows));
  assert.ok(rows.length >= 4);
  assert.deepEqual(
    rows.map((r) => r.time),
    ['1:00', '4:00', '7:40', '9:00'],
  );
  assert.ok(rows.some((r) => r.time === '7:40'));
  assert.ok(rows.some((r) => r.time === '9:00'));
  for (const row of rows) {
    assert.ok(row.range.length > 0);
    assert.ok(row.note.length > 0);
  }

  // 每次返回新数组，页面修改不影响下一次
  rows[0].time = 'MUTATED';
  assert.equal(durationRows()[0].time, '1:00');
});

test('formatDataInfo：156 名干员 / 数据日期 / 简中服 / 数据版本', () => {
  const info = formatDataInfo({
    operatorCount: 156,
    validTagCount: 29,
    updatedAt: '2026-12-13T09:58:26Z',
    version: 1,
    server: 'cn',
  });

  assert.equal(info.operatorCount, 156);
  assert.equal(info.operatorText, '156 名干员');
  assert.equal(info.tagCount, 29);
  assert.equal(info.tagText, '29 个标签');
  assert.equal(info.date, '2026-12-13');
  assert.equal(info.dateText, '2026-12-13');
  assert.equal(info.server, 'cn');
  assert.equal(info.serverText, '简中服');
  assert.equal(info.version, 1);
  assert.equal(info.versionText, 'v1');
  assert.equal(
    info.line,
    '156 名干员 · 数据日期 2026-12-13 · 简中服 · 数据版本 v1',
  );
});

test('formatDataInfo：缺失输入不崩溃', () => {
  const info = formatDataInfo(null);
  assert.equal(info.operatorText, '0 名干员');
  assert.equal(info.dateText, '未知');
  assert.equal(info.serverText, '未知');
  assert.equal(info.versionText, '未知');
  assert.ok(info.line.indexOf('0 名干员') === 0);
});

/* ------------------------------------------------------------------ */
/* 与真实求解器联调                                                     */
/* ------------------------------------------------------------------ */

test('真实求解器：分类覆盖全部组合且视图可直接展示', () => {
  const runtime = createRuntime(
    require('../src/data/operators.js'),
    tagsModule,
  );
  assert.equal(runtime.dataInfo.operatorCount, 156);

  const combos = runtime.solver.analyze(['近战位', '输出', '资深干员']);
  assert.ok(combos.length > 0);

  const groups = classifyCombos(combos, 4);
  assert.equal(
    groups.good.length +
      groups.mech.length +
      groups.wasted.length +
      groups.bad.length,
    combos.length,
  );

  // 每个分类内部保持 solver 给出的相对顺序
  const goodPositions = groups.good.map((c) => combos.indexOf(c));
  for (let i = 1; i < goodPositions.length; i++) {
    assert.ok(goodPositions[i] > goodPositions[i - 1]);
  }

  const view = toComboView(combos[0], false);
  assert.ok(view.tagsText.length > 0);
  assert.ok(view.time.length > 0);
  assert.equal(typeof view.summary, 'string');
  assert.ok(view.summary.indexOf(view.tagsText) === 0);
  assert.deepEqual(view.members, []);

  const withNames = toComboView(combos[0], true);
  assert.ok(withNames.members.length > 0);

  // countText 与 Combo 自身口径一致（wasted 的人数范围文案）
  const wastedCombos = runtime.solver.analyze(['新手']);
  assert.ok(wastedCombos.length > 0);
  const wastedView = toComboView(wastedCombos[0], false);
  assert.equal(wastedView.wastedOnLongRun, true);
  assert.equal(wastedView.countText, wastedCombos[0].countText());
});

test('真实标签表：MAX_SELECTED=5 且 29 个默认标签均能分组', () => {
  assert.equal(MAX_SELECTED, 5);
  assert.equal(DEFAULT_VALID_TAGS.length, tagsModule.validTags.length);

  const groups = groupTags(DEFAULT_VALID_TAGS);
  let count = 0;
  for (const group of groups) count += group.tags.length;
  assert.equal(count, 29);
});

test('quickVerdict：资深系必得（标签不会被划）', () => {
  const runtime = createRuntime(
    require('../src/data/operators.js'),
    require('../src/data/tags.js'),
  );

  const senior = quickVerdict(runtime.solver.analyze(['高级资深干员']));
  assert.equal(senior.tone, 'senior');
  assert.equal(senior.line1, '高级资深干员 → 必得 6★ · 最高 6★');
  assert.equal(senior.line2, '时长必须 9:00 · 标签不会被划');

  const mid = quickVerdict(runtime.solver.analyze(['资深干员']));
  assert.equal(mid.tone, 'senior');
  assert.equal(mid.line1, '资深干员 → 必得 5★ · 最高 5★');
});

test('quickVerdict：风险组合写「保住标签」，稳出写「被划也不亏」', () => {
  const runtime = createRuntime(
    require('../src/data/operators.js'),
    require('../src/data/tags.js'),
  );

  const risk = quickVerdict(runtime.solver.analyze(['特种干员']));
  assert.equal(risk.tone, 'risk');
  assert.equal(risk.line1, '特种干员 → 保住标签 4★ 起 · 最高 5★');
  assert.equal(risk.line2, '时长 7:40 · 被划则 3★ 起');

  const stable = quickVerdict(runtime.solver.analyze(['输出']));
  assert.equal(stable.tone, 'stable');
  assert.equal(stable.line1, '输出 → 保底 3★ · 最高 5★');
  assert.equal(stable.line2, '时长 7:40 · 标签被划也不亏');
});

test('quickVerdict：只有支援机械 / 只有 wasted / 多组高星计数', () => {
  const runtime = createRuntime(
    require('../src/data/operators.js'),
    require('../src/data/tags.js'),
  );

  const mech = quickVerdict(runtime.solver.analyze(['支援机械']));
  assert.equal(mech.tone, 'mech');
  assert.equal(mech.line1, '只有 1★ 支援机械');
  assert.equal(mech.line2, '寻访拿不到 · 只能公招短时长');

  const wasted = quickVerdict(runtime.solver.analyze(['新手']));
  assert.equal(wasted.tone, 'wasted');
  assert.equal(wasted.line1, '这组标签在长时长招不到人');

  const multi = quickVerdict(runtime.solver.analyze(['控场', '远程位']));
  assert.equal(multi.tone, 'risk');
  assert.equal(multi.line3, '其他必出：控场+远程位 4★', '多组高星应在第三行点名，实际：' + multi.line3);

  assert.equal(quickVerdict([]), null);
});

test('quickVerdict：第三行点名其他必出组合，超出记数，无则空', () => {
  const runtime = createRuntime(
    require('../src/data/operators.js'),
    require('../src/data/tags.js'),
  );

  // 5 标签全高星池：首行取最佳（含更多标签），其余点名
  const dense = quickVerdict(runtime.solver.analyze(['控场', '减速', '远程位', '治疗', '位移']));
  assert.equal(dense.line3, '其他必出：减速+位移 5★、控场+减速+远程位 5★、控场 4★、…另 4 组');

  // 资深系：各资深子组合也能必出，应在第三行列出
  const senior = quickVerdict(runtime.solver.analyze(['资深干员', '近战位', '输出', '治疗', '位移']));
  assert.ok(senior.line3.indexOf('资深干员+近战位 5★') >= 0, '资深子组合应点名：' + senior.line3);

  // 普通无高星：第三行为空串，UI 不渲染
  const plain = quickVerdict(runtime.solver.analyze(['输出']));
  assert.equal(plain.tone, 'stable');
  assert.equal(plain.line3, '');
});

test('verdictView：分层视图模型与 Android VerdictCard 同口径', () => {
  const runtime = createRuntime(
    require('../src/data/operators.js'),
    require('../src/data/tags.js'),
  );

  // 风险组合：双指标（标签保留/时长保底）+ 备选点名
  const risk = verdictView(quickVerdict(runtime.solver.analyze(['控场', '爆发', '减速'])));
  assert.equal(risk.tone, 'risk');
  assert.equal(risk.pickTags, '控场 + 减速');
  assert.equal(risk.time, '7:40');
  assert.deepEqual(risk.metrics, [
    { label: '标签保留', value: '5★', cls: 'm-target' },
    { label: '时长保底', value: '3★', cls: 'm-floor' },
  ]);
  assert.equal(risk.single, null);
  assert.equal(risk.alternatives.length, 2);
  assert.equal(risk.alternatives[0].tagsText, '控场');
  assert.equal(risk.alternatives[0].star, '4★');
  assert.equal(risk.alternatives[0].starCls, 's4');

  // 资深锁：单条说明而非双指标
  const senior = verdictView(quickVerdict(runtime.solver.analyze(['高级资深干员'])));
  assert.equal(senior.single, '必得 6★ · 资深标签不会被划');
  assert.equal(senior.metrics, null);
  assert.equal(senior.toneLabel, '锁星');

  // 支援机械与长时长无用的说明行
  const mech = verdictView(quickVerdict(runtime.solver.analyze(['支援机械'])));
  assert.equal(mech.single, '目标 1★ · 仅限公招，时长不超过 3:50');
  const wasted = verdictView(quickVerdict(runtime.solver.analyze(['新手'])));
  assert.equal(wasted.single, '标签保留时 2★ · 7:40 起无法招到');
});

test('groupCombosByRarity：按标签保留星级分组，需高资在最后且组内保持求解器序', () => {
  const runtime = createRuntime(
    require('../src/data/operators.js'),
    require('../src/data/tags.js'),
  );

  const sections = groupCombosByRarity(runtime.solver.analyze(['控场', '位移']));
  assert.deepEqual(sections.map(function (s) { return s.title; }), ['4★ 组合', '需高资']);
  assert.equal(sections[0].count, 2);
  assert.equal(sections[1].count, 1);
  // 组内顺序仍是求解器排序（控场在位移前）
  assert.equal(sections[0].combos[0].tags.join(''), '控场');
  assert.ok(sections[1].combos[0].requiresTopSenior);

  // 支援机械+输出：机械归 1★ 组而不是单独分区
  const mech = groupCombosByRarity(runtime.solver.analyze(['支援机械', '输出']));
  assert.equal(mech[0].title, '3★ 组合');
  assert.equal(mech[mech.length - 1].title, '1★ 组合');
});

test('comboCondition：与 Android PrtsComboBlock 条件行同口径', () => {
  const runtime = createRuntime(
    require('../src/data/operators.js'),
    require('../src/data/tags.js'),
  );

  const combos = runtime.solver.analyze(['控场', '位移']);
  const needSenior = combos.find(function (c) { return c.requiresTopSenior; });
  assert.equal(comboCondition(needSenior), '仅匹配到 6★，不选高级资深干员无法招募');

  const output = runtime.solver.analyze(['输出'])[0];
  assert.equal(comboCondition(output), '时长保底 3★ · 最高 5★');

  const risk = runtime.solver.analyze(['控场'])[0];
  assert.equal(comboCondition(risk), '标签保留 4–5★ · 时长保底 3★');

  const mech = runtime.solver.analyze(['支援机械'])[0];
  assert.equal(comboCondition(mech), '仅 1:00–3:50 可招募');

  const senior = runtime.solver.analyze(['资深干员'])[0];
  assert.equal(comboCondition(senior), '资深锁定 5★');
});
