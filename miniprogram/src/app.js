'use strict';

/**
 * 小程序入口：只做本地数据装配。
 *
 * 启动时加载随包提交的 data 模块与 core 运行时；任何一步失败都只记录
 * globalData.error，交给首页显示明确的错误态 —— 页面必须能解释原因，
 * 不能白屏。
 *
 * 本应用没有网络调用：没有 wx.request / uploadFile / cloud。
 */
App({
  globalData: {
    solver: null,
    corrector: null,
    dataInfo: null,
    error: '',
  },

  onLaunch() {
    const g = this.globalData;
    try {
      // 按产品约束在 onLaunch 内 require，确保加载异常也能被捕获成错误文案
      const operatorsFile = require('./data/operators.js');
      const tagsFile = require('./data/tags.js');
      const core = require('./core/index.js');

      if (!core || typeof core.createRuntime !== 'function') {
        throw new Error('core/index.js 缺少 createRuntime');
      }

      const runtime = core.createRuntime(operatorsFile, tagsFile);
      g.solver = runtime.solver;
      g.corrector = runtime.corrector;
      g.dataInfo = runtime.dataInfo;
      g.error = '';
    } catch (e) {
      const detail =
        e && typeof e.message === 'string' && e.message.length > 0
          ? e.message
          : String(e);
      g.solver = null;
      g.corrector = null;
      g.dataInfo = null;
      g.error = '数据加载失败：' + detail;
      // 开发者工具控制台保留完整堆栈；用户界面只看到上面的简短文案
      console.error('[app] 公招数据加载失败', e);
    }
  },
});
