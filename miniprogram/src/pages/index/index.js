'use strict';

/**
 * 首页：手动点选标签 → 本地求解 → 结果卡片。
 *
 * 所有派生字段（分组、n/5、分类、结果视图模型、摘要、人数文案）都先算好再
 * setData；WXML 里只做属性绑定，不调用方法。
 */

const {
  MAX_SELECTED,
  groupTags,
  toggleTag,
  classifyCombos,
  toComboView,
  quickVerdict,
  durationRows,
  formatDataInfo,
} = require('../../ui/logic.js');

/** 干员名默认不展示；页面开关仅供本地核对 */
const SHOW_OPERATOR_NAMES = false;

/** 给分组里的标签补上 active 标记，供 WXML 直接绑定 */
function decorateGroups(groups, selected) {
  const out = [];
  for (let i = 0; i < groups.length; i++) {
    const group = groups[i];
    const tags = [];
    for (let j = 0; j < group.tags.length; j++) {
      const name = group.tags[j];
      tags.push({
        name: name,
        active: selected.indexOf(name) >= 0,
      });
    }
    out.push({
      key: group.key,
      title: group.title,
      en: group.en,
      tags: tags,
    });
  }
  return out;
}

Page({
  data: {
    // 运行状态
    error: '',
    dataReady: false,
    dataStatusText: '初始化中',
    info: null,

    // 选择
    groups: [],
    selected: [],
    verdict: null,
    selectedCount: 0,
    selectedCountText: '0/' + MAX_SELECTED,
    selectedLimit: MAX_SELECTED,
    selectedFull: false,
    hasSelection: false,
    hint: '',

    // 选项
    showNames: SHOW_OPERATOR_NAMES,

    // 结果
    hasResult: false,
    result: null,

    // 参考
    durationList: durationRows(),
    durationOpen: false,
  },

  onLoad() {
    this.runtime = null;
    this.tagGroups = [];
    this.lastCombos = [];
    this.initRuntime();
  },

  /** 从 App.globalData 取运行时；任何缺失都落到可读的错误态 */
  initRuntime() {
    let app = null;
    try {
      app = typeof getApp === 'function' ? getApp() : null;
    } catch (e) {
      app = null;
    }
    const g = app && app.globalData ? app.globalData : {};
    const solver = g.solver;
    const corrector = g.corrector;
    const dataInfo = g.dataInfo;
    const validTags =
      corrector && Array.isArray(corrector.validTags)
        ? corrector.validTags
        : [];

    let error = typeof g.error === 'string' ? g.error : '';
    if (!error) {
      if (!app) {
        error = '小程序初始化异常：未取得 App 实例';
      } else if (!solver || typeof solver.analyze !== 'function') {
        error = '运行时缺失：求解器未初始化';
      } else if (!corrector || validTags.length === 0) {
        error = '运行时缺失：标签数据为空';
      } else if (!dataInfo || !(dataInfo.operatorCount > 0)) {
        error = '数据不足：干员数据为空';
      }
    }

    if (error) {
      this.runtime = null;
      this.tagGroups = [];
      this.setData({
        error: error,
        dataReady: false,
        dataStatusText: '数据异常',
        info: null,
        groups: [],
        selected: [],
        selectedCount: 0,
        selectedCountText: '0/' + MAX_SELECTED,
        selectedFull: false,
        hasSelection: false,
        hint: '',
        hasResult: false,
        result: null,
        verdict: null,
      });
      return;
    }

    this.runtime = {
      solver: solver,
      corrector: corrector,
      dataInfo: dataInfo,
    };
    this.tagGroups = groupTags(validTags);
    this.lastCombos = [];

    const info = formatDataInfo(dataInfo);
    this.setData({
      error: '',
      dataReady: true,
      dataStatusText: '本地数据就绪',
      info: info,
      groups: decorateGroups(this.tagGroups, []),
      selected: [],
      selectedCount: 0,
      selectedCountText: '0/' + MAX_SELECTED,
      selectedFull: false,
      hasSelection: false,
      hint: '',
      hasResult: false,
      result: null,
      verdict: null,
    });
  },

  /** 实时速览：任何求解异常都静默降级为不显示，绝不能打断选择交互 */
  computeVerdict(selected) {
    try {
      if (!this.runtime || selected.length === 0) return null;
      return quickVerdict(this.runtime.solver.analyze(selected));
    } catch (e) {
      return null;
    }
  },

  /** 选择变化后统一刷新派生字段，并作废旧结果 */
  applySelection(selected, hint) {
    const next = selected.slice();
    this.lastCombos = [];
    this.setData({
      selected: next,
      groups: decorateGroups(this.tagGroups, next),
      selectedCount: next.length,
      selectedCountText: next.length + '/' + MAX_SELECTED,
      selectedFull: next.length >= MAX_SELECTED,
      hasSelection: next.length > 0,
      hint: hint || '',
      hasResult: false,
      result: null,
      verdict: this.computeVerdict(next),
    });
  },

  flashHint(text) {
    this.setData({ hint: text });
    if (typeof wx !== 'undefined' && typeof wx.showToast === 'function') {
      wx.showToast({
        title: text,
        icon: 'none',
        duration: 1600,
      });
    }
  },

  onTagTap(e) {
    if (this.data.error) return;
    const tag =
      e && e.currentTarget && e.currentTarget.dataset
        ? e.currentTarget.dataset.tag
        : '';
    if (typeof tag !== 'string' || tag.length === 0) return;

    const result = toggleTag(this.data.selected, tag, MAX_SELECTED);
    if (!result.ok) {
      if (result.reason === 'limit') {
        this.flashHint('最多选择 ' + MAX_SELECTED + ' 个标签');
      } else {
        this.flashHint('无法选择该标签');
      }
      return;
    }
    this.applySelection(result.selected, '');
  },

  onClear() {
    if (this.data.error) return;
    if (this.data.selected.length === 0) {
      this.setData({ hint: '' });
      return;
    }
    this.applySelection([], '');
  },

  onCalculate() {
    if (this.data.error) return;
    if (!this.runtime) {
      this.setData({ error: '运行时未就绪，请重启小程序后重试' });
      return;
    }
    const selected = this.data.selected;
    if (selected.length === 0) {
      this.flashHint('请先选择至少 1 个标签');
      return;
    }

    try {
      // 求解器内部至多枚举 3 标签组合；selected 最多 5 个
      const combos = this.runtime.solver.analyze(selected);
      this.renderCombos(combos, this.data.showNames);
      this.setData({ hint: '' });
    } catch (e) {
      const detail =
        e && typeof e.message === 'string' && e.message.length > 0
          ? e.message
          : String(e);
      this.setData({
        hint: '求解失败：' + detail,
        hasResult: false,
        result: null,
      });
    }
  },

  buildCard(combo, showNames) {
    const view = toComboView(combo, showNames);
    try {
      view.adviceText = this.runtime
        ? this.runtime.solver.advice(combo)
        : '';
    } catch (e) {
      view.adviceText = '';
    }
    return view;
  },

  renderCombos(combos, showNames) {
    const groups = classifyCombos(combos, 4);

    const good = [];
    for (let i = 0; i < groups.good.length; i++) {
      good.push(this.buildCard(groups.good[i], showNames));
    }
    const mech = [];
    for (let i = 0; i < groups.mech.length; i++) {
      mech.push(this.buildCard(groups.mech[i], showNames));
    }
    const bad = [];
    for (let i = 0; i < groups.bad.length; i++) {
      bad.push(this.buildCard(groups.bad[i], showNames));
    }
    const wasted = [];
    for (let i = 0; i < groups.wasted.length; i++) {
      wasted.push(this.buildCard(groups.wasted[i], showNames));
    }

    let primary = null;
    let primaryLabel = '';
    let moreGood = good;
    let mechList = mech;
    let badList = bad;

    // 首推顺序与 Kotlin render 的「最好的一个」一致：
    // 4★+ > 低于 4★ 的最高组合 > 支援机械（1★，寻访拿不到）。
    // 支援机械永远保留在自己的分组里，避免被当成最高星级推荐。
    if (good.length > 0) {
      primary = good[0];
      primaryLabel = '首推';
      moreGood = good.slice(1);
    } else if (bad.length > 0) {
      primary = bad[0];
      primaryLabel = '当前最佳';
      badList = bad.slice(1);
    } else if (mech.length > 0) {
      primary = mech[0];
      primaryLabel = '支援机械';
      mechList = mech.slice(1);
    }

    this.lastCombos = combos;
    this.setData({
      hasResult: true,
      verdict: quickVerdict(combos, 4),
      result: {
        primary: primary,
        primaryLabel: primaryLabel,
        noPrimary: primary === null,
        moreGood: moreGood,
        mechList: mechList,
        badList: badList,
        wastedList: wasted,
        hasMoreGood: moreGood.length > 0,
        hasMechList: mechList.length > 0,
        hasBadList: badList.length > 0,
        hasWastedList: wasted.length > 0,
        noCombo: combos.length === 0,
        noGood: groups.good.length === 0,
        totalCount: combos.length,
        goodCount: good.length,
        mechCount: mech.length,
        badCount: bad.length,
        wastedCount: wasted.length,
      },
    });
  },

  onToggleNames(e) {
    const showNames = !!(e && e.detail && e.detail.value);
    this.setData({ showNames: showNames });
    if (this.lastCombos && this.lastCombos.length > 0) {
      this.renderCombos(this.lastCombos, showNames);
    }
  },

  onToggleDuration() {
    this.setData({ durationOpen: !this.data.durationOpen });
  },
});
