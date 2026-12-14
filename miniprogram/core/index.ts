/**
 * 运行时组装层：小程序页面只从这里取东西。
 *
 * 全部使用相对导入（编译为 CommonJS 后是 require('./xxx')），
 * 这样微信开发者工具与 Node 测试都能直接加载。
 */

export {
  RecruitSolver,
  Combo,
  MAX_TAGS,
  RARE_TAGS,
  STAR,
  MIN_LEN_BOOST_2,
  MIN_LEN_BOOST_3,
  MIN_LEN_RARE,
  isSeniorTag,
  requiredMinutes,
  fmtMinutes,
  durationTable,
  rankOf,
  combinations,
} from './recruitSolver';
export type { Op } from './recruitSolver';

export { TagCorrector, DEFAULT_VALID_TAGS } from './tagCorrector';

export { TagAssigner } from './tagAssigner';

export {
  DataError,
  SUPPORTED_DATA_VERSION,
  parseOperators,
  parseTags,
  loadSolver,
  loadCorrector,
  loadFromModules,
  loadFromModules as createRuntime,
} from './operatorRepository';
export type {
  OpEntry,
  OperatorsFile,
  TagsFile,
  DataInfo,
  Runtime,
} from './operatorRepository';
