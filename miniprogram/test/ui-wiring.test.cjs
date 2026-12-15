'use strict';

/**
 * 静态接线测试：没有微信开发者工具时，用最小成本验证
 *   · WXML 里所有 bind / catch 事件处理函数都能在 Page 配置里找到；
 *   · <template is="..."> 引用的模板都已定义；
 *   · app.js / index.js 的相对 require 路径真实存在；
 *   · project.config.json 的 miniprogramRoot 与 app.json 页面路径自洽。
 *
 * 它不能替代真机渲染，只能挡住「事件名拼错 / 模板名拼错 / 路径写错」
 * 这类一打开页面就报错的问题。
 */

const test = require('node:test');
const assert = require('node:assert');
const fs = require('node:fs');
const path = require('node:path');

const ROOT = path.join(__dirname, '..');
const SRC = path.join(ROOT, 'src');
const WXML = path.join(SRC, 'pages', 'index', 'index.wxml');
const PAGE_DIR = path.join(SRC, 'pages', 'index');

/** 载入 index.js：桩掉 Page/getApp/wx，拿到 Page 配置 */
function loadPageConfig() {
  const calls = [];
  const prev = {
    Page: global.Page,
    getApp: global.getApp,
    wx: global.wx,
  };
  global.Page = function (config) {
    calls.push(config);
  };
  global.getApp = function () {
    return { globalData: {} };
  };
  global.wx = {};
  try {
    delete require.cache[require.resolve(path.join(PAGE_DIR, 'index.js'))];
    require(path.join(PAGE_DIR, 'index.js'));
  } finally {
    global.Page = prev.Page;
    global.getApp = prev.getApp;
    global.wx = prev.wx;
  }
  assert.strictEqual(calls.length, 1, 'index.js 应恰好调用一次 Page()');
  return calls[0];
}

function readWxml() {
  return fs.readFileSync(WXML, 'utf8');
}

function attrValues(source, name) {
  const re = new RegExp(name + '="([^"]+)"', 'g');
  const out = [];
  let m;
  while ((m = re.exec(source)) !== null) out.push(m[1]);
  return out;
}

test('WXML 事件处理函数都存在于 Page 配置', () => {
  const wxml = readWxml();
  const config = loadPageConfig();
  const handlers = [];
  const re = /\b(?:bind|catch)(?::)?[a-z]+="([^"]+)"/g;
  let m;
  while ((m = re.exec(wxml)) !== null) handlers.push(m[1]);

  assert.ok(handlers.length > 0, '应至少找到一个事件绑定');
  const missing = [];
  const seen = {};
  for (let i = 0; i < handlers.length; i++) {
    const name = handlers[i];
    if (seen[name]) continue;
    seen[name] = true;
    if (typeof config[name] !== 'function') missing.push(name);
  }
  assert.deepStrictEqual(missing, [], 'WXML 引用了未定义的处理函数：' + missing.join(', '));
});

test('WXML 模板引用都有对应定义', () => {
  const wxml = readWxml();
  const defined = attrValues(wxml, 'name');
  const used = attrValues(wxml, 'is');
  assert.ok(defined.length > 0, '应定义至少一个 template');
  const missing = used.filter((name) => defined.indexOf(name) < 0);
  assert.deepStrictEqual(missing, [], '未定义的模板：' + missing.join(', '));
});

test('app.js / index.js 的相对 require 都能解析到文件', () => {
  const files = [path.join(SRC, 'app.js'), path.join(PAGE_DIR, 'index.js')];
  for (let i = 0; i < files.length; i++) {
    const file = files[i];
    const source = fs.readFileSync(file, 'utf8');
    const re = /require\(\s*['"](\.[^'"]+)['"]\s*\)/g;
    let m;
    while ((m = re.exec(source)) !== null) {
      const target = path.resolve(path.dirname(file), m[1]);
      const found =
        fs.existsSync(target) ||
        fs.existsSync(target + '.js') ||
        fs.existsSync(path.join(target, 'index.js'));
      assert.ok(found, path.basename(file) + ' 的 require 目标不存在：' + m[1]);
    }
  }
});

test('project.config.json 与 app.json 页面路径自洽', () => {
  const project = JSON.parse(fs.readFileSync(path.join(ROOT, 'project.config.json'), 'utf8'));
  const app = JSON.parse(fs.readFileSync(path.join(SRC, 'app.json'), 'utf8'));
  assert.strictEqual(project.miniprogramRoot, 'src/');
  assert.ok(Array.isArray(app.pages) && app.pages.length > 0, 'app.json 应声明页面');
  for (let i = 0; i < app.pages.length; i++) {
    const base = path.join(SRC, app.pages[i]);
    for (const ext of ['.js', '.wxml', '.json']) {
      assert.ok(fs.existsSync(base + ext), '缺少页面文件：' + app.pages[i] + ext);
    }
  }
});

test('WXML 不引用网络或相机 API（离线约束）', () => {
  const wxml = readWxml();
  const raw = fs.readFileSync(path.join(PAGE_DIR, 'index.js'), 'utf8') +
    fs.readFileSync(path.join(SRC, 'app.js'), 'utf8') +
    fs.readFileSync(path.join(SRC, 'ui', 'logic.js'), 'utf8');
  // 注释里会提到这些 API（说明「没有网络调用」），扫描前先去掉注释
  const js = raw
    .replace(/\/\*[\s\S]*?\*\//g, '')
    .replace(/(^|[^:])\/\/[^\n]*/g, '$1');
  const banned = [
    'wx.request',
    'wx.uploadFile',
    'wx.downloadFile',
    'wx.cloud',
    'wx.connectSocket',
    'wx.createCameraContext',
    'chooseImage',
    'getUserMedia',
  ];
  for (let i = 0; i < banned.length; i++) {
    assert.ok(wxml.indexOf(banned[i]) < 0, 'WXML 出现禁用 API：' + banned[i]);
    assert.ok(js.indexOf(banned[i]) < 0, 'JS 出现禁用 API：' + banned[i]);
  }
});

test('renderCombos：按标签保留星级分节，需高资独立分节，支援机械不再单列首推', () => {
  const config = loadPageConfig();
  const core = require(path.join(SRC, 'core', 'index.js'));
  const runtime = core.createRuntime(
    require(path.join(SRC, 'data', 'operators.js')),
    require(path.join(SRC, 'data', 'tags.js')),
  );

  const ctx = {
    runtime: runtime,
    data: { showNames: false },
    buildCard: config.buildCard,
    setData: function (patch) {
      this.data = Object.assign({}, this.data, patch);
    },
  };

  // 控场+位移：「控场+位移」只匹配六星但没有高资标签 → 独立「需高资」节
  config.renderCombos.call(ctx, runtime.solver.analyze(['控场', '位移']), false);
  let result = ctx.data.result;
  const titles = result.sections.map(function (sec) { return sec.title; });
  assert.ok(titles.indexOf('需高资') > 0, '应有需高资分节：' + titles.join('/'));
  assert.ok(titles.indexOf('需高资') > titles.indexOf('4★ 组合'), '需高资应在可用组合之后');
  const needSenior = result.sections[result.sections.length - 1];
  assert.equal(needSenior.title, '需高资');
  assert.ok(
    needSenior.cards[0].conditionText.indexOf('高级资深') >= 0,
    '需高资条件行应说明必须选高资：' + needSenior.cards[0].conditionText,
  );
  assert.equal(typeof ctx.data.verdictCard.pickTags, 'string');
  assert.equal(ctx.data.verdictCard.time.length > 0, true);

  // 支援机械+输出：机械不抢首推，按星级归入 1★ 分组
  config.renderCombos.call(ctx, runtime.solver.analyze(['支援机械', '输出']), false);
  result = ctx.data.result;
  const first = result.sections[0];
  assert.equal(first.rarityCls, 's3', '首个分节应是 3★（输出）：' + JSON.stringify(first.title));
  const mechSection = result.sections[result.sections.length - 1];
  assert.equal(mechSection.title, '1★ 组合');
});

test('applySelection：选完标签立即给出速览 verdict，清空后消失', () => {
  const config = loadPageConfig();
  const core = require(path.join(SRC, 'core', 'index.js'));
  const runtime = core.createRuntime(
    require(path.join(SRC, 'data', 'operators.js')),
    require(path.join(SRC, 'data', 'tags.js')),
  );
  const logic = require(path.join(SRC, 'ui', 'logic.js'));

  const ctx = {
    runtime: runtime,
    tagGroups: logic.groupTags(runtime.corrector.validTags),
    lastCombos: [],
    computeVerdict: config.computeVerdict,
    data: {},
    setData: function (patch) {
      this.data = Object.assign({}, this.data, patch);
    },
  };

  config.applySelection.call(ctx, ['特种干员'], '');
  const verdict = ctx.data.verdict;
  assert.ok(verdict, '选择后应立即有 verdict');
  assert.equal(verdict.tone, 'risk');
  assert.ok(verdict.line1.indexOf('4★') > 0, '速览第一行应点出高星：' + verdict.line1);
  assert.equal(ctx.data.hasResult, false, '速览不应展开完整结果');

  config.applySelection.call(ctx, [], '');
  assert.equal(ctx.data.verdict, null, '清空后 verdict 消失');
});
