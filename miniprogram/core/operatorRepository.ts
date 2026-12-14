/**
 * 干员数据仓库：解析 operators.json / tags.json 并构造 RecruitSolver。
 *
 * 逐行移植自 core/src/main/kotlin/com/arkrecruit/core/OperatorRepository.kt。
 *
 * 加载原则与参考实现一致：**先全部解析校验完，再一次性交付**；
 * 任何一条非法就整体抛异常 —— 宁可「数据加载失败」让用户看到，
 * 也不给半个数据集静默算出错误结论。
 */

import { RecruitSolver } from './recruitSolver';
import type { Op } from './recruitSolver';
import { TagCorrector } from './tagCorrector';
import { isKotlinBlank } from './kotlinText';

/** 与 Kotlin OperatorRepository.OpEntry 一致 */
export interface OpEntry {
  name: string;
  rarity: number;
  tags: string[];
}

/** 与 Kotlin OperatorRepository.OperatorsFile 一致（缺省值已补齐） */
export interface OperatorsFile {
  version: number;
  server: string;
  source: string;
  updatedAt: string;
  sha256: string;
  operators: OpEntry[];
}

/** 与 Kotlin OperatorRepository.TagsFile 一致（缺省值已补齐） */
export interface TagsFile {
  version: number;
  server: string;
  updatedAt: string;
  validTags: string[];
  ocrAliases: Record<string, string[]>;
}

/** 运行时组装层交给 UI 的数据摘要 */
export interface DataInfo {
  operatorCount: number;
  validTagCount: number;
  updatedAt: string;
  version: number;
  server: string;
}

/** loadFromModules / createRuntime 的返回值 */
export interface Runtime {
  solver: RecruitSolver;
  corrector: TagCorrector;
  dataInfo: DataInfo;
}

/** 数据加载失败（对应 Kotlin 的 OperatorRepository.DataException） */
export class DataError extends Error {
  readonly cause: unknown;

  constructor(message: string, cause?: unknown) {
    super(message);
    this.name = 'DataError';
    this.cause = cause;
    // target 为 ES2019 时 TS 会原样保留 class extends Error，但显式修正更稳妥
    Object.setPrototypeOf(this, DataError.prototype);
  }
}

/** 当前支持的数据结构版本（与 tools/fetch_maa_data.py 的 DATA_VERSION 对应） */
export const SUPPORTED_DATA_VERSION = 1;

const INT_MIN = -2147483648;
const INT_MAX = 2147483647;

function describeError(e: unknown): string {
  if (e instanceof Error && typeof e.message === 'string') return e.message;
  return String(e);
}

function isRecord(v: unknown): v is Record<string, unknown> {
  return typeof v === 'object' && v !== null && !Array.isArray(v);
}

function parseFailure(fileName: string, detail: string): DataError {
  return new DataError(fileName + ' 解析失败: ' + detail);
}

function requireRecord(v: unknown, fileName: string, where: string): Record<string, unknown> {
  if (!isRecord(v)) {
    throw parseFailure(fileName, where + ' 不是 JSON 对象');
  }
  return v;
}

function requireInt(
  obj: Record<string, unknown>,
  key: string,
  fileName: string,
  where: string,
): number {
  const v = obj[key];
  if (typeof v !== 'number' || !Number.isInteger(v) || v < INT_MIN || v > INT_MAX) {
    throw parseFailure(fileName, where + ' 字段 ' + key + ' 缺失或不是整数');
  }
  return v;
}

function requireString(
  obj: Record<string, unknown>,
  key: string,
  fileName: string,
  where: string,
): string {
  const v = obj[key];
  if (typeof v !== 'string') {
    throw parseFailure(fileName, where + ' 字段 ' + key + ' 缺失或不是字符串');
  }
  return v;
}

function optionalString(
  obj: Record<string, unknown>,
  key: string,
  fallback: string,
  fileName: string,
  where: string,
): string {
  if (!(key in obj) || obj[key] === undefined) return fallback;
  const v = obj[key];
  if (typeof v !== 'string') {
    throw parseFailure(fileName, where + ' 字段 ' + key + ' 不是字符串');
  }
  return v;
}

function requireStringArray(
  v: unknown,
  fileName: string,
  where: string,
): string[] {
  if (!Array.isArray(v)) {
    throw parseFailure(fileName, where + ' 不是数组');
  }
  const out: string[] = [];
  for (let i = 0; i < v.length; i++) {
    if (typeof v[i] !== 'string') {
      throw parseFailure(fileName, where + '[' + i + '] 不是字符串');
    }
    out.push(v[i]);
  }
  return out;
}

/** 结构校验：类型错误等价于 kotlinx.serialization 的解析失败 */
function normalizeOperators(raw: unknown): OperatorsFile {
  const obj = requireRecord(raw, 'operators.json', '顶层');
  const version = requireInt(obj, 'version', 'operators.json', '顶层');
  const server = optionalString(obj, 'server', 'cn', 'operators.json', '顶层');
  const source = optionalString(obj, 'source', '', 'operators.json', '顶层');
  const updatedAt = optionalString(obj, 'updatedAt', '', 'operators.json', '顶层');
  const sha256 = optionalString(obj, 'sha256', '', 'operators.json', '顶层');

  const opsRaw = obj['operators'];
  if (!Array.isArray(opsRaw)) {
    throw parseFailure('operators.json', '顶层 字段 operators 缺失或不是数组');
  }
  const operators: OpEntry[] = [];
  for (let i = 0; i < opsRaw.length; i++) {
    const where = 'operators[' + i + ']';
    const entry = requireRecord(opsRaw[i], 'operators.json', where);
    const name = requireString(entry, 'name', 'operators.json', where);
    const rarity = requireInt(entry, 'rarity', 'operators.json', where);
    const tags = requireStringArray(entry['tags'], 'operators.json', where + '.tags');
    operators.push({ name, rarity, tags });
  }

  return { version, server, source, updatedAt, sha256, operators };
}

/** 结构校验：类型错误等价于 kotlinx.serialization 的解析失败 */
function normalizeTags(raw: unknown): TagsFile {
  const obj = requireRecord(raw, 'tags.json', '顶层');
  const version = requireInt(obj, 'version', 'tags.json', '顶层');
  const server = optionalString(obj, 'server', 'cn', 'tags.json', '顶层');
  const updatedAt = optionalString(obj, 'updatedAt', '', 'tags.json', '顶层');
  const validTags = requireStringArray(
    obj['validTags'],
    'tags.json',
    '顶层.validTags',
  );

  const ocrAliases: Record<string, string[]> = {};
  const aliasesRaw = obj['ocrAliases'];
  if (aliasesRaw !== undefined) {
    const aliasesObj = requireRecord(aliasesRaw, 'tags.json', '顶层.ocrAliases');
    const keys = Object.keys(aliasesObj);
    for (const tag of keys) {
      ocrAliases[tag] = requireStringArray(
        aliasesObj[tag],
        'tags.json',
        '顶层.ocrAliases[' + tag + ']',
      );
    }
  }

  return { version, server, updatedAt, validTags, ocrAliases };
}

/** 与 Kotlin parseOperators 的语义校验部分逐条对齐 */
function validateOperators(file: OperatorsFile): void {
  if (file.version > SUPPORTED_DATA_VERSION) {
    throw new DataError(
      'operators.json 数据版本 ' +
        file.version +
        ' 高于应用支持的 ' +
        SUPPORTED_DATA_VERSION +
        '，请升级应用',
    );
  }
  if (file.operators.length === 0) {
    throw new DataError('operators.json 干员列表为空');
  }
  const seen = new Set<string>();
  for (const op of file.operators) {
    if (isKotlinBlank(op.name)) throw new DataError('存在空名干员');
    if (seen.has(op.name)) throw new DataError('干员名重复: ' + op.name);
    seen.add(op.name);
    if (!(op.rarity >= 1 && op.rarity <= 6)) {
      throw new DataError('干员 ' + op.name + ' 星级越界(1..6): ' + op.rarity);
    }
    if (op.tags.length === 0) {
      throw new DataError('干员 ' + op.name + ' 没有标签');
    }
  }
  if (file.operators.length < 100) {
    throw new DataError(
      '干员总数 ' + file.operators.length + ' 过少（<100），数据不完整',
    );
  }
}

/** 与 Kotlin parseTags 的语义校验部分逐条对齐（版本号不检查，与 Kotlin 一致） */
function validateTags(file: TagsFile): void {
  if (file.validTags.length === 0) {
    throw new DataError('tags.json 合法标签为空');
  }
}

export function parseOperators(text: string): OperatorsFile {
  let raw: unknown;
  try {
    raw = JSON.parse(text) as unknown;
  } catch (e) {
    throw new DataError('operators.json 解析失败: ' + describeError(e), e);
  }
  const file = normalizeOperators(raw);
  validateOperators(file);
  return file;
}

export function parseTags(text: string): TagsFile {
  let raw: unknown;
  try {
    raw = JSON.parse(text) as unknown;
  } catch (e) {
    throw new DataError('tags.json 解析失败: ' + describeError(e), e);
  }
  const file = normalizeTags(raw);
  validateTags(file);
  return file;
}

/**
 * 数据文件 → 求解器。干员标签必须在合法标签表内（与 fetch 脚本同一道防线）。
 */
export function loadSolver(
  operatorsText: string,
  validTags?: readonly string[] | null,
): RecruitSolver {
  const file = parseOperators(operatorsText);
  return buildSolver(file, validTags);
}

export function loadCorrector(tagsText: string): TagCorrector {
  const file = parseTags(tagsText);
  return new TagCorrector(file.validTags, file.ocrAliases);
}

function buildSolver(
  file: OperatorsFile,
  validTags?: readonly string[] | null,
): RecruitSolver {
  const ops: Op[] = [];
  for (const op of file.operators) {
    ops.push({ name: op.name, rarity: op.rarity, tags: op.tags.slice() });
  }
  const solver = new RecruitSolver(ops);
  if (validTags !== undefined && validTags !== null) {
    const valid = new Set<string>(validTags);
    const unknown: string[] = [];
    solver.allTags.forEach((t) => {
      if (!valid.has(t)) unknown.push(t);
    });
    // Kotlin 的 allTags 是 HashMap keySet，迭代序属于哈希实现细节；
    // 错误文案统一按字典序输出，保证同样数据得到同样消息。
    unknown.sort();
    if (unknown.length > 0) {
      throw new DataError(
        '干员数据出现未知标签 [' + unknown.join(', ') + '] —— 需要更新标签表',
      );
    }
  }
  return solver;
}

/**
 * 小程序 require 的数据模块（已解析对象）→ 运行时。
 *
 * 与 parseOperators/parseTags 走**同一套**结构校验与语义校验，
 * 只是入口不需要再做一次 JSON.parse。
 */
export function loadFromModules(
  operatorsFile: unknown,
  tagsFile: unknown,
): Runtime {
  const ops = normalizeOperators(operatorsFile);
  validateOperators(ops);
  const tags = normalizeTags(tagsFile);
  validateTags(tags);

  const solver = buildSolver(ops, tags.validTags);
  const corrector = new TagCorrector(tags.validTags, tags.ocrAliases);
  const dataInfo: DataInfo = {
    operatorCount: ops.operators.length,
    validTagCount: tags.validTags.length,
    updatedAt: ops.updatedAt,
    version: ops.version,
    server: ops.server,
  };
  return { solver, corrector, dataInfo };
}
