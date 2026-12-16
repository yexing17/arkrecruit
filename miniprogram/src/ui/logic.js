'use strict';

/**
 * 手动标签版 MVP 的纯视图逻辑。
 *
 * 约束：
 *   · 纯 CommonJS，不引用 wx API，也不依赖小程序运行时 —— Node 测试可直接 require；
 *   · 不修改传入参数，所有返回的新数组/新对象都可安全交给页面 setData；
 *   · 星级、分类、人数文案与 core/recruitSolver 的口径保持一致，
 *     页面模板只消费这里预计算好的字段，不在 WXML 里调用方法。
 */

/** 一次最多选 5 个标签（手动版产品约束，与求解器内部 MAX_TAGS=3 不是一回事） */
const MAX_SELECTED = 5;

/** 星级展示表，与 core/recruitSolver.STAR 一致 */
const STAR = ['', '1★', '2★', '3★', '4★', '5★', '6★'];

/** 分组定义：顺序即页面展示顺序 */
const GROUP_DEFS = [
  { key: 'seniority', title: '资历', en: 'SENIORITY' },
  { key: 'class', title: '职业', en: 'CLASS' },
  { key: 'position', title: '位置', en: 'POSITION' },
  { key: 'trait', title: '特性', en: 'TRAIT' },
  { key: 'other', title: '其他', en: 'OTHER' },
];

const SENIORITY_TAGS = ['新手', '资深干员', '高级资深干员'];
const CLASS_TAGS = [
  '近卫干员',
  '狙击干员',
  '重装干员',
  '医疗干员',
  '辅助干员',
  '术师干员',
  '特种干员',
  '先锋干员',
];
const POSITION_TAGS = ['近战位', '远程位'];
const TRAIT_TAGS = [
  '控场',
  '爆发',
  '治疗',
  '支援',
  '费用回复',
  '输出',
  '生存',
  '群攻',
  '防护',
  '减速',
  '削弱',
  '快速复活',
  '位移',
  '召唤',
  '支援机械',
  '元素',
];

/** 标签 → 分组 key；未知标签归 other */
function tagGroupKey(tag) {
  if (SENIORITY_TAGS.indexOf(tag) >= 0) return 'seniority';
  if (CLASS_TAGS.indexOf(tag) >= 0) return 'class';
  if (POSITION_TAGS.indexOf(tag) >= 0) return 'position';
  if (TRAIT_TAGS.indexOf(tag) >= 0) return 'trait';
  return 'other';
}

/**
 * 合法标签按页面分组。
 *
 * @param {ReadonlyArray<string>} validTags
 * @returns {Array<{key:string,title:string,en:string,tags:string[]}>}
 *   资历 / 职业 / 位置 / 特性，未知标签归「其他」；空分组不返回。
 *   组内保持输入顺序，重复与空串被忽略。
 */
function groupTags(validTags) {
  const byKey = {};
  const groups = [];
  for (let i = 0; i < GROUP_DEFS.length; i++) {
    const def = GROUP_DEFS[i];
    const group = {
      key: def.key,
      title: def.title,
      en: def.en,
      tags: [],
    };
    byKey[def.key] = group;
    groups.push(group);
  }

  const list = Array.isArray(validTags) ? validTags : [];
  const seen = {};
  for (let i = 0; i < list.length; i++) {
    const raw = list[i];
    if (typeof raw !== 'string' || raw.length === 0) continue;
    if (Object.prototype.hasOwnProperty.call(seen, raw)) continue;
    seen[raw] = true;
    byKey[tagGroupKey(raw)].tags.push(raw);
  }

  const out = [];
  for (let i = 0; i < groups.length; i++) {
    if (groups[i].tags.length > 0) out.push(groups[i]);
  }
  return out;
}

/**
 * 点选/取消一个标签。
 *
 * @param {ReadonlyArray<string>} selected 当前已选（不修改）
 * @param {string} tag 点击的标签
 * @param {number} [max=5]
 * @returns {{selected:string[], ok:boolean, reason:'added'|'removed'|'limit'|'empty'}}
 *   第 max+1 个被拒绝；重复点击取消；返回的 selected 一定是新数组。
 */
function toggleTag(selected, tag, max) {
  const limit =
    typeof max === 'number' && isFinite(max) && max >= 0
      ? Math.floor(max)
      : MAX_SELECTED;

  // 先复制并去重，保证不可变且输出无重复
  const list = [];
  if (Array.isArray(selected)) {
    for (let i = 0; i < selected.length; i++) {
      const t = selected[i];
      if (typeof t === 'string' && t.length > 0 && list.indexOf(t) < 0) {
        list.push(t);
      }
    }
  }

  if (typeof tag !== 'string' || tag.length === 0) {
    return { selected: list, ok: false, reason: 'empty' };
  }

  const idx = list.indexOf(tag);
  if (idx >= 0) {
    list.splice(idx, 1);
    return { selected: list, ok: true, reason: 'removed' };
  }

  if (list.length >= limit) {
    return { selected: list, ok: false, reason: 'limit' };
  }

  list.push(tag);
  return { selected: list, ok: true, reason: 'added' };
}

/**
 * 按求解器报告的口径把组合分成四类，组内顺序与输入（即 solver 顺序）一致。
 *
 * 优先级与 RecruitSolver.render 相同：支援机械 > 长时长无用 > 必出星级阈值。
 *
 * @param {ReadonlyArray<object>} combos
 * @param {number} [minGood=4]
 * @returns {{good:object[], mech:object[], wasted:object[], bad:object[]}}
 */
function classifyCombos(combos, minGood) {
  const threshold = typeof minGood === 'number' ? minGood : 4;
  const good = [];
  const mech = [];
  const wasted = [];
  const bad = [];

  const list = Array.isArray(combos) ? combos : [];
  for (let i = 0; i < list.length; i++) {
    const combo = list[i];
    if (!combo || typeof combo !== 'object') continue;
    if (combo.supportMech) {
      mech.push(combo);
    } else if (combo.wastedOnLongRun) {
      wasted.push(combo);
    } else if (Number(combo.guaranteed) >= threshold) {
      good.push(combo);
    } else {
      bad.push(combo);
    }
  }

  return { good: good, mech: mech, wasted: wasted, bad: bad };
}

/**
 * 组合成员 → Android PRTS 式干员卡视图。
 *
 * @param {object} combo toComboView 的输入（solver Combo 或其成员展开结果）
 * @param {object} assets {avatars, classOf, classIconFiles}（src/data/avatars.js）
 * @returns {Array<{name,rarity,star,starCls,avatarSrc,hasAvatar,classIconSrc,className,only}>}
 *   星级保持求解器顺序（不降序重排）。
 */
function operatorCardViews(combo, assets) {
  const groups = memberGroupsOf(combo);
  const avatars = assets && assets.avatars ? assets.avatars : {};
  const classOf = assets && assets.classOf ? assets.classOf : {};
  const classIconFiles = assets && assets.classIconFiles ? assets.classIconFiles : {};

  const out = [];
  for (let i = 0; i < groups.groups.length; i++) {
    const rarity = groups.groups[i].rarity;
    const names = groups.groups[i].names;
    for (let j = 0; j < names.length; j++) {
      const name = names[j];
      const file = avatars[name];
      const cls = classOf[name] || '';
      out.push({
        name: name,
        rarity: rarity,
        star: rarity + '★',
        starCls: 's' + rarity,
        avatarSrc: file ? '/assets/avatars/' + file : '',
        hasAvatar: !!file,
        classIconSrc: cls && classIconFiles[cls] ? '/assets/classes/' + classIconFiles[cls] + '.webp' : '',
        className: cls,
      });
    }
  }
  return out;
}

/** 数字星级 → "5★"；越界显示 "—" */
function starText(rarity) {
  const n = Number(rarity);
  if (isFinite(n) && n >= 1 && n <= 6 && Math.floor(n) === n) {
    return STAR[n];
  }
  return '—';
}

/** 与 Combo.countText() 相同口径；优先用 combo 自身方法，纯对象也能算 */
function countTextOf(combo) {
  if (typeof combo.countText === 'function') {
    try {
      return String(combo.countText());
    } catch (e) {
      // 落到下面的纯数据兜底
    }
  }

  let count = Number(combo.count);
  if (!isFinite(count) || count < 0) count = 0;
  if (count === 0) {
    const by = combo.byRarity;
    if (by instanceof Map) {
      by.forEach(function (names) {
        if (Array.isArray(names)) count += names.length;
      });
    } else if (by && typeof by === 'object') {
      const keys = Object.keys(by);
      for (let i = 0; i < keys.length; i++) {
        const names = by[keys[i]];
        if (Array.isArray(names)) count += names.length;
      }
    }
  }

  if (combo.wastedOnLongRun) {
    const lo = starText(combo.guaranteed);
    const hi = starText(combo.ceiling);
    if (lo === hi) return count + ' 人（仅' + lo + '）';
    return count + ' 人（仅' + lo + '~' + hi + '）';
  }
  return count + ' 人';
}

/**
 * byRarity → 页面可迭代的成员分组，星级从高到低。
 * Map 与普通对象都接受；名字保持求解器给出的顺序。
 */
function memberGroupsOf(combo) {
  const by = combo.byRarity;
  const pairs = [];

  if (by instanceof Map) {
    by.forEach(function (names, rarity) {
      pairs.push([Number(rarity), names]);
    });
  } else if (by && typeof by === 'object') {
    const keys = Object.keys(by);
    for (let i = 0; i < keys.length; i++) {
      pairs.push([Number(keys[i]), by[keys[i]]]);
    }
  }

  const valid = [];
  for (let i = 0; i < pairs.length; i++) {
    const rarity = pairs[i][0];
    const names = pairs[i][1];
    if (!isFinite(rarity) || !Array.isArray(names)) continue;
    const clean = [];
    for (let j = 0; j < names.length; j++) {
      if (typeof names[j] === 'string' && names[j].length > 0) {
        clean.push(names[j]);
      }
    }
    if (clean.length > 0) {
      valid.push({ rarity: rarity, names: clean });
    }
  }

  valid.sort(function (a, b) {
    return b.rarity - a.rarity;
  });

  const groups = [];
  const members = [];
  for (let i = 0; i < valid.length; i++) {
    const rarity = valid[i].rarity;
    const names = valid[i].names;
    groups.push({
      rarity: rarity,
      star: starText(rarity),
      names: names.slice(),
      namesText: names.join('、'),
    });
    for (let j = 0; j < names.length; j++) members.push(names[j]);
  }

  return { groups: groups, members: members };
}

/** 资深系标签：只有这两个会把星级锁死，且 9:00 下不会被划 */
function isSeniorTags(tags) {
  return (
    tags.indexOf('资深干员') >= 0 || tags.indexOf('高级资深干员') >= 0
  );
}

/**
 * Combo → 页面视图模型。
 *
 * 所有展示字段都预计算好，WXML 只做属性绑定。
 *
 * @param {object} combo 求解器 Combo（或同形状纯对象）
 * @param {boolean} showNames 是否展示干员名（默认页面关闭）
 * @returns {object}
 */
function toComboView(combo, showNames) {
  const c = combo && typeof combo === 'object' ? combo : {};
  const tags = Array.isArray(c.tags)
    ? c.tags.filter(function (t) {
        return typeof t === 'string' && t.length > 0;
      })
    : [];
  const tagsText = tags.join(' + ');
  const time = typeof c.minTime === 'string' && c.minTime.length > 0
    ? c.minTime
    : '—';

  const guaranteed = Number(c.guaranteed);
  const ceiling = Number(c.ceiling);
  const floor = Number(c.timeFloor);
  const guaranteedSafe = isFinite(guaranteed) ? guaranteed : 0;
  const ceilingSafe = isFinite(ceiling) ? ceiling : 0;
  const floorSafe = isFinite(floor) ? floor : 0;

  const seniorLock = isSeniorTags(tags);
  const supportMech = !!c.supportMech;
  const wastedOnLongRun = !!c.wastedOnLongRun;

  const guaranteedStar = starText(guaranteedSafe);
  const ceilingStar = starText(ceilingSafe);
  const floorStar = starText(floorSafe);
  const showRisk = !seniorLock && floorSafe < guaranteedSafe;
  const showStable = !seniorLock && floorSafe >= guaranteedSafe;

  let statusText;
  let statusTone;
  if (seniorLock) {
    statusTone = 'senior';
    statusText = '必得 ' + guaranteedStar + ' · 标签不会被划';
  } else if (wastedOnLongRun) {
    statusTone = 'wasted';
    statusText = '长时长无用 · 只能短时长碰 1~2★';
  } else if (showStable) {
    statusTone = 'stable';
    statusText = '稳出 ' + floorStar + ' · 时长保底';
  } else {
    statusTone = 'risk';
    statusText =
      '稳出 ' + floorStar + ' · 标签未被划才有 ' + guaranteedStar;
  }

  const countText = countTextOf(c);

  // 摘要口径与 RecruitSolver.summaryLine 一致
  let summary = tagsText + '  ' + time;
  if (seniorLock) {
    summary += '  必得' + guaranteedStar;
  } else if (floorSafe >= guaranteedSafe) {
    summary += '  稳出' + floorStar;
  } else {
    summary += '  稳出' + floorStar + '，标签未被划才有' + guaranteedStar;
  }
  summary += '  共' + countText;

  const wantNames = !!showNames;
  const membersResult = wantNames
    ? memberGroupsOf(c)
    : { groups: [], members: [] };

  return {
    key: tagsText,
    tags: tags.slice(),
    tagsText: tagsText,
    time: time,
    guaranteed: guaranteedSafe,
    ceiling: ceilingSafe,
    timeFloor: floorSafe,
    guaranteedStar: guaranteedStar,
    ceilingStar: ceilingStar,
    floorStar: floorStar,
    showRisk: showRisk,
    statusText: statusText,
    statusTone: statusTone,
    seniorLock: seniorLock,
    supportMech: supportMech,
    wastedOnLongRun: wastedOnLongRun,
    hasRareTag: !!c.hasRareTag,
    requiresTopSenior: !!c.requiresTopSenior,
    starCls: 's' + guaranteedSafe,
    count: Number(c.count) || 0,
    countText: countText,
    summary: summary,
    showNames: wantNames,
    members: membersResult.members,
    memberGroups: membersResult.groups,
    membersText: membersResult.members.join('、'),
  };
}

/**
 * 选完标签立即给出的一两行速览（不等用户点「计算推荐」）。
 *
 * 口径与 solver/render 一致，用词刻意保留「保住标签 / 被划则」的区别：
 *   · 资深系是唯一标签不会被划的情形 → 必得；
 *   · 稳出（时长兜底 ≥ 必出）→ 保底，被划也不怕；
 *   · 其他 → 保住标签才有高星，被划则回落到时长保底。
 *
 * @param {ReadonlyArray<object>} combos solver.analyze() 的组合
 * @param {number} [minGood=4]
 * @returns {{line1:string,line2:string,tone:string}|null} 空输入返回 null。
 *   tone: senior | stable | risk | mech | wasted，供 UI 上色。
 */
function quickVerdict(combos, minGood) {
  const groups = classifyCombos(combos, minGood);

  const toneLabels = { senior: '锁星', stable: '推荐', risk: '首选', mech: '短时', wasted: '短时' };

  if (groups.good.length === 0 && groups.bad.length === 0 && groups.mech.length === 0) {
    if (groups.wasted.length > 0) {
      return {
        line1: '这组标签在长时长招不到人',
        line2: '只能短时长碰 1~2★',
        line3: '',
        tone: 'wasted',
        toneLabel: toneLabels.wasted,
        pick: groups.wasted[0],
        alternatives: [],
        remaining: 0,
      };
    }
    return null;
  }

  if (groups.good.length === 0 && groups.bad.length === 0 && groups.mech.length > 0) {
    return {
      line1: '只有 1★ 支援机械',
      line2: '寻访拿不到 · 只能公招短时长',
      line3: '',
      tone: 'mech',
      toneLabel: toneLabels.mech,
      pick: groups.mech[0],
      alternatives: [],
      remaining: 0,
    };
  }

  const pick = groups.good.length > 0
    ? groups.good[0]
    : groups.bad[0];
  const tagsText = Array.isArray(pick.tags) ? pick.tags.join(' + ') : '';
  const guaranteed = Number(pick.guaranteed) || 0;
  const ceiling = Number(pick.ceiling) || 0;
  const floor = Number(pick.timeFloor) || 0;
  const time = typeof pick.minTime === 'string' && pick.minTime.length > 0
    ? pick.minTime
    : '—';
  const seniorLock = isSeniorTags(pick.tags);
  const ceilingText = ' · 最高 ' + starText(ceiling);

  // 其他能必出（4★+）的组合也要点名：用户要据此决定招募时选哪几个标签。
  // 首行已经占了 good[0]，这里从 good[1] 起列至多 3 个，超出记数。
  // 结构化字段（pick/alternatives/remaining）与 Android core.Verdict 对齐：
  // 展示层直接复用组合对象，不解析文案，也不重新排序。
  const others = groups.good.slice(1);
  const alternatives = others.slice(0, 3);
  const remaining = others.length - alternatives.length;
  const parts = [];
  for (let i = 0; i < alternatives.length; i++) {
    const c = alternatives[i];
    const ct = Array.isArray(c.tags) ? c.tags.join('+') : '';
    parts.push(ct + ' ' + starText(Number(c.guaranteed) || 0));
  }
  const line3 = parts.length === 0 ? ''
    : '其他必出：' + parts.join('、') + (remaining > 0 ? '、…另 ' + remaining + ' 组' : '');

  if (seniorLock) {
    return {
      line1: tagsText + ' → 必得 ' + starText(guaranteed) + ceilingText,
      line2: '时长必须 9:00 · 标签不会被划',
      line3: line3,
      tone: 'senior',
      toneLabel: toneLabels.senior,
      pick: pick,
      alternatives: alternatives,
      remaining: remaining,
    };
  }
  if (floor >= guaranteed) {
    return {
      line1: tagsText + ' → 保底 ' + starText(floor) + ceilingText,
      line2: '时长 ' + time + ' · 标签被划也不亏',
      line3: line3,
      tone: 'stable',
      toneLabel: toneLabels.stable,
      pick: pick,
      alternatives: alternatives,
      remaining: remaining,
    };
  }
  return {
    line1: tagsText + ' → 保住标签 ' + starText(guaranteed) + ' 起' + ceilingText,
    line2: '时长 ' + time + ' · 被划则 ' + starText(floor) + ' 起',
    line3: line3,
    tone: 'risk',
    toneLabel: toneLabels.risk,
    pick: pick,
    alternatives: alternatives,
    remaining: remaining,
  };
}

/**
 * 结果分节视图：与 Android ResultList 同口径。
 *
 * 按「标签保留时的最低星级」分组（不是保底——时长才是保底）；
 * 「需高资」组合（仅匹配六星但没选高级资深干员）独立放最后：
 * 它只匹配到 6★ 却没高资标签，混进 6★ 组会误导成可以招募。
 *
 * @param {ReadonlyArray<object>} combos solver.analyze() 的组合
 * @returns {Array<{rarity:number|null,title:string,starText:string,combos:object[]}>}
 *   按稀有度降序；null（需高资）在最后；组内保持求解器排序。
 */
function groupCombosByRarity(combos) {
  const byKey = new Map();
  const list = Array.isArray(combos) ? combos : [];
  for (let i = 0; i < list.length; i++) {
    const c = list[i];
    if (!c || typeof c !== 'object') continue;
    const key = c.requiresTopSenior ? null : Number(c.guaranteed) || 0;
    if (!byKey.has(key)) byKey.set(key, []);
    byKey.get(key).push(c);
  }
  const keys = Array.from(byKey.keys()).sort((a, b) => {
    if (a === null) return 1;
    if (b === null) return -1;
    return b - a;
  });
  return keys.map((k) => ({
    rarity: k,
    title: k === null ? '需高资' : starText(k) + ' 组合',
    starText: k === null ? '需高资' : starText(k),
    count: byKey.get(k).length,
    combos: byKey.get(k),
  }));
}

/**
 * 单个组合的条件行文案（与 Android PrtsComboBlock 对齐）。
 *
 * @param {object} combo 求解器 Combo（或 toComboView 的视图模型）
 * @returns {string}
 */
function comboCondition(combo) {
  const star = function (r) { return starText(r); };
  if (combo.requiresTopSenior) return '仅匹配到 6★，不选高级资深干员无法招募';
  const tags = Array.isArray(combo.tags) ? combo.tags : [];
  if (combo.isSeniorLock || combo.seniorLock || isSeniorTags(tags)) {
    return '资深锁定 ' + star(combo.guaranteed);
  }
  if (combo.supportMech) return '仅 1:00–3:50 可招募';
  if (combo.wastedOnLongRun) return '7:40 起无法招到';
  if (Number(combo.guaranteed) > Number(combo.timeFloor)) {
    return '标签保留 ' + starRangeOf(combo.guaranteed, combo.ceiling) +
      ' · 时长保底 ' + star(combo.timeFloor);
  }
  return '时长保底 ' + star(combo.timeFloor) + ' · 最高 ' + star(combo.ceiling);
}

/** 星级区间文案（与 Android starRange 对齐） */
function starRangeOf(low, high) {
  const lo = Number(low) || 0;
  const hi = Number(high) || 0;
  if (lo === hi) return lo + '★';
  return lo + '–' + hi + '★';
}

/**
 * 速览 → 分层卡片视图模型（与 Android VerdictCard 同口径）。
 *
 * 不再渲染整句 line1/line2/line3，而是：角标 + 首选标签 + 时钟时长 +
 * 「标签保留 / 时长保底」双指标 + 备选组合点名。文案直接由组合字段生成，
 * 不解析速览整句，也不重新排序。
 *
 * @param {object} verdict quickVerdict() 的返回（含 pick/alternatives/remaining）
 * @returns {object|null}
 */
function verdictView(verdict) {
  if (!verdict || typeof verdict !== 'object') return null;
  const pick = verdict.pick;
  if (!pick || typeof pick !== 'object') return null;

  const guaranteed = Number(pick.guaranteed) || 0;
  const ceiling = Number(pick.ceiling) || 0;
  const floor = Number(pick.timeFloor) || 0;
  const tone = typeof verdict.tone === 'string' ? verdict.tone : '';

  // 单条说明（senior/mech/wasted）或双指标（stable/risk），与 Android 一致
  let single = null;
  let metrics = null;
  if (tone === 'senior') {
    single = '必得 ' + starText(guaranteed) + ' · 资深标签不会被划';
  } else if (tone === 'mech') {
    single = '目标 1★ · 仅限公招，时长不超过 3:50';
  } else if (tone === 'wasted') {
    single = '标签保留时 ' + starText(guaranteed) + ' · 7:40 起无法招到';
  } else {
    metrics = [
      { label: '标签保留', value: starRangeOf(guaranteed, ceiling), cls: 'm-target' },
      { label: '时长保底', value: starText(floor), cls: 'm-floor' },
    ];
  }

  const alternatives = [];
  const alts = Array.isArray(verdict.alternatives) ? verdict.alternatives : [];
  for (let i = 0; i < alts.length; i++) {
    const c = alts[i];
    if (!c || !Array.isArray(c.tags)) continue;
    alternatives.push({
      tagsText: c.tags.join('+'),
      star: (Number(c.guaranteed) || 0) + '★',
      starCls: 's' + (Number(c.guaranteed) || 0),
    });
  }

  return {
    tone: tone,
    toneLabel: typeof verdict.toneLabel === 'string' ? verdict.toneLabel : '',
    pickTags: Array.isArray(pick.tags) ? pick.tags.join(' + ') : '',
    time: typeof pick.minTime === 'string' ? pick.minTime : '—',
    starCls: 's' + guaranteed,
    single: single,
    metrics: metrics,
    alternatives: alternatives,
    remaining: Number(verdict.remaining) || 0,
  };
}

/** 时长参考行（页面折叠面板 + Node 测试共用） */
function durationRows() {
  return [
    {
      time: '1:00',
      range: '1~4★',
      note: '基础池，标签被划也不亏得离谱',
    },
    {
      time: '4:00',
      range: '2~5★',
      note: '下限提到 2★',
    },
    {
      time: '7:40',
      range: '3~5★',
      note: '下限提到 3★，普通组合的常用档',
    },
    {
      time: '9:00',
      range: '3~5★',
      note: '资深 / 高级资深必得 5★ / 6★',
    },
  ];
}

const SERVER_LABELS = {
  cn: '简中服',
  zh: '简中服',
  en: '国际服',
  global: '国际服',
  jp: '日服',
  kr: '韩服',
};

/** 数据信息 → 页脚展示字段 */
function formatDataInfo(dataInfo) {
  const info =
    dataInfo && typeof dataInfo === 'object' ? dataInfo : {};

  let operatorCount = Number(info.operatorCount);
  if (!isFinite(operatorCount) || operatorCount < 0) operatorCount = 0;
  operatorCount = Math.floor(operatorCount);

  let tagCount = Number(info.validTagCount);
  if (!isFinite(tagCount) || tagCount < 0) tagCount = 0;
  tagCount = Math.floor(tagCount);

  const updatedAt = typeof info.updatedAt === 'string' ? info.updatedAt : '';
  const date = updatedAt.length >= 10 ? updatedAt.slice(0, 10) : '';
  const dateText = date.length > 0 ? date : '未知';

  const serverRaw = typeof info.server === 'string' ? info.server : '';
  const serverKey = serverRaw.toLowerCase();
  const serverText = SERVER_LABELS[serverKey] || serverRaw || '未知';

  let version = null;
  if (info.version !== undefined && info.version !== null) {
    const n = Number(info.version);
    if (isFinite(n) && Math.floor(n) === n) version = n;
  }
  const versionText = version === null ? '未知' : 'v' + version;

  const operatorText = operatorCount + ' 名干员';
  const tagText = tagCount + ' 个标签';

  const line = [
    operatorText,
    '数据日期 ' + dateText,
    serverText,
    '数据版本 ' + versionText,
  ].join(' · ');

  return {
    operatorCount: operatorCount,
    operatorText: operatorText,
    tagCount: tagCount,
    tagText: tagText,
    date: date,
    dateText: dateText,
    server: serverRaw,
    serverText: serverText,
    version: version,
    versionText: versionText,
    line: line,
  };
}

module.exports = {
  MAX_SELECTED: MAX_SELECTED,
  groupTags: groupTags,
  toggleTag: toggleTag,
  classifyCombos: classifyCombos,
  toComboView: toComboView,
  quickVerdict: quickVerdict,
  groupCombosByRarity: groupCombosByRarity,
  comboCondition: comboCondition,
  starRangeOf: starRangeOf,
  verdictView: verdictView,
  operatorCardViews: operatorCardViews,
  durationRows: durationRows,
  formatDataInfo: formatDataInfo,
};
