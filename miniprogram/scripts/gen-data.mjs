#!/usr/bin/env node
// 把仓库根目录 data/operators.json、data/tags.json 转成小程序可 require 的 CommonJS 模块。
//
// 为什么要转：微信小程序的 require 只可靠支持 .js；JSON 直接 require 在部分基础库/
// 工具链上不可用。生成物提交进仓库，开发者工具打开即用，无需先跑 Node。
//
// 完整性：operators.json 顶部的 sha256 是 tools/fetch_maa_data.py 用
// json.dumps(ops, ensure_ascii=False, sort_keys=True) 算出来的；这里用同一口径复算，
// 对不上就失败——防止「改了数据忘了更新哈希」的静默漂移（Android 端只解析不校验）。
import { createHash } from 'node:crypto';
import { readFileSync, writeFileSync, mkdirSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const root = join(dirname(fileURLToPath(import.meta.url)), '..');
const dataDir = join(root, '..', 'data');
const outDir = join(root, 'src', 'data');

/** 复刻 Python json.dumps(obj, ensure_ascii=False, sort_keys=True) 的字节输出 */
function pyJsonDumps(value) {
  if (value === null) return 'null';
  if (typeof value === 'string' || typeof value === 'number' || typeof value === 'boolean') {
    return JSON.stringify(value);
  }
  if (Array.isArray(value)) {
    return '[' + value.map(pyJsonDumps).join(', ') + ']';
  }
  const keys = Object.keys(value).sort();
  return '{' + keys.map((k) => JSON.stringify(k) + ': ' + pyJsonDumps(value[k])).join(', ') + '}';
}

function sha256(text) {
  return createHash('sha256').update(text, 'utf8').digest('hex');
}

function readJson(name) {
  return JSON.parse(readFileSync(join(dataDir, name), 'utf8'));
}

const operatorsFile = readJson('operators.json');
const tagsFile = readJson('tags.json');

if (!operatorsFile || !Array.isArray(operatorsFile.operators)) {
  throw new Error('operators.json 缺少 operators 数组');
}
if (!tagsFile || !Array.isArray(tagsFile.validTags)) {
  throw new Error('tags.json 缺少 validTags 数组');
}

const opsDigest = sha256(pyJsonDumps(operatorsFile.operators));
if (operatorsFile.sha256 && opsDigest !== operatorsFile.sha256) {
  throw new Error(
    `operators.json 内容哈希不匹配：文件内 ${operatorsFile.sha256}，实算 ${opsDigest}。` +
      '数据被手改过？请重新运行 tools/fetch_maa_data.py。',
  );
}

const tagsBody = { validTags: tagsFile.validTags, ocrAliases: tagsFile.ocrAliases ?? {} };
const tagsDigest = sha256(pyJsonDumps(tagsBody));

function emit(name, source, obj) {
  const text =
    `// 由 scripts/gen-data.mjs 从 ${source} 生成，勿手改。\n` +
    `// 重新生成：cd miniprogram && npm run build\n` +
    `module.exports = ${JSON.stringify(obj, null, 1)};\n`;
  writeFileSync(join(outDir, `${name}.js`), text, 'utf8');
}

mkdirSync(outDir, { recursive: true });
emit('operators', 'data/operators.json', operatorsFile);
emit('tags', 'data/tags.json', tagsFile);

const manifest = {
  operators: {
    version: operatorsFile.version,
    server: operatorsFile.server ?? 'cn',
    count: operatorsFile.operators.length,
    updatedAt: operatorsFile.updatedAt ?? '',
    source: operatorsFile.source ?? '',
    contentSha256: opsDigest,
  },
  tags: {
    version: tagsFile.version,
    server: tagsFile.server ?? 'cn',
    updatedAt: tagsFile.updatedAt ?? '',
    validTagCount: tagsFile.validTags.length,
    aliasTagCount: Object.keys(tagsBody.ocrAliases).length,
    contentSha256: tagsDigest,
  },
};
emit('manifest', 'data/operators.json 与 data/tags.json', manifest);

// 头像与职业映射（源自 Android assets/avatars.json 与职业标签推导，与 Android classOf 同口径）
{
  const avatarRaw = JSON.parse(
    readFileSync(join(root, '..', 'app', 'src', 'main', 'assets', 'avatars.json'), 'utf8'),
  );
  const classTags = [
    ['近卫干员', '近卫'], ['狙击干员', '狙击'], ['重装干员', '重装'],
    ['医疗干员', '医疗'], ['辅助干员', '辅助'], ['术师干员', '术师'],
    ['特种干员', '特种'], ['先锋干员', '先锋'],
  ];
  const classOf = {};
  for (const op of operatorsFile.operators) {
    for (const [tag, cls] of classTags) {
      if (op.tags.includes(tag)) { classOf[op.name] = cls; break; }
    }
  }
  const classIconFiles = {
    近卫: 'guard', 狙击: 'sniper', 重装: 'defender', 医疗: 'medic',
    辅助: 'supporter', 术师: 'caster', 特种: 'specialist', 先锋: 'vanguard',
  };
  emit('avatars', 'app/src/main/assets/avatars.json + operators.json 职业标签推导', {
    avatars: avatarRaw.map,
    classOf,
    classIconFiles,
  });
}

console.log(
  `data: ${manifest.operators.count} 名干员 · ${manifest.tags.validTagCount} 个标签 · ` +
    `${manifest.tags.aliasTagCount} 组别名 · operators sha256=${opsDigest.slice(0, 16)}…`,
);
