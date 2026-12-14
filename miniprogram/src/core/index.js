"use strict";
/**
 * 运行时组装层：小程序页面只从这里取东西。
 *
 * 全部使用相对导入（编译为 CommonJS 后是 require('./xxx')），
 * 这样微信开发者工具与 Node 测试都能直接加载。
 */
Object.defineProperty(exports, "__esModule", { value: true });
exports.createRuntime = exports.loadFromModules = exports.loadCorrector = exports.loadSolver = exports.parseTags = exports.parseOperators = exports.SUPPORTED_DATA_VERSION = exports.DataError = exports.TagAssigner = exports.DEFAULT_VALID_TAGS = exports.TagCorrector = exports.combinations = exports.rankOf = exports.durationTable = exports.fmtMinutes = exports.requiredMinutes = exports.isSeniorTag = exports.MIN_LEN_RARE = exports.MIN_LEN_BOOST_3 = exports.MIN_LEN_BOOST_2 = exports.STAR = exports.RARE_TAGS = exports.MAX_TAGS = exports.Combo = exports.RecruitSolver = void 0;
var recruitSolver_1 = require("./recruitSolver");
Object.defineProperty(exports, "RecruitSolver", { enumerable: true, get: function () { return recruitSolver_1.RecruitSolver; } });
Object.defineProperty(exports, "Combo", { enumerable: true, get: function () { return recruitSolver_1.Combo; } });
Object.defineProperty(exports, "MAX_TAGS", { enumerable: true, get: function () { return recruitSolver_1.MAX_TAGS; } });
Object.defineProperty(exports, "RARE_TAGS", { enumerable: true, get: function () { return recruitSolver_1.RARE_TAGS; } });
Object.defineProperty(exports, "STAR", { enumerable: true, get: function () { return recruitSolver_1.STAR; } });
Object.defineProperty(exports, "MIN_LEN_BOOST_2", { enumerable: true, get: function () { return recruitSolver_1.MIN_LEN_BOOST_2; } });
Object.defineProperty(exports, "MIN_LEN_BOOST_3", { enumerable: true, get: function () { return recruitSolver_1.MIN_LEN_BOOST_3; } });
Object.defineProperty(exports, "MIN_LEN_RARE", { enumerable: true, get: function () { return recruitSolver_1.MIN_LEN_RARE; } });
Object.defineProperty(exports, "isSeniorTag", { enumerable: true, get: function () { return recruitSolver_1.isSeniorTag; } });
Object.defineProperty(exports, "requiredMinutes", { enumerable: true, get: function () { return recruitSolver_1.requiredMinutes; } });
Object.defineProperty(exports, "fmtMinutes", { enumerable: true, get: function () { return recruitSolver_1.fmtMinutes; } });
Object.defineProperty(exports, "durationTable", { enumerable: true, get: function () { return recruitSolver_1.durationTable; } });
Object.defineProperty(exports, "rankOf", { enumerable: true, get: function () { return recruitSolver_1.rankOf; } });
Object.defineProperty(exports, "combinations", { enumerable: true, get: function () { return recruitSolver_1.combinations; } });
var tagCorrector_1 = require("./tagCorrector");
Object.defineProperty(exports, "TagCorrector", { enumerable: true, get: function () { return tagCorrector_1.TagCorrector; } });
Object.defineProperty(exports, "DEFAULT_VALID_TAGS", { enumerable: true, get: function () { return tagCorrector_1.DEFAULT_VALID_TAGS; } });
var tagAssigner_1 = require("./tagAssigner");
Object.defineProperty(exports, "TagAssigner", { enumerable: true, get: function () { return tagAssigner_1.TagAssigner; } });
var operatorRepository_1 = require("./operatorRepository");
Object.defineProperty(exports, "DataError", { enumerable: true, get: function () { return operatorRepository_1.DataError; } });
Object.defineProperty(exports, "SUPPORTED_DATA_VERSION", { enumerable: true, get: function () { return operatorRepository_1.SUPPORTED_DATA_VERSION; } });
Object.defineProperty(exports, "parseOperators", { enumerable: true, get: function () { return operatorRepository_1.parseOperators; } });
Object.defineProperty(exports, "parseTags", { enumerable: true, get: function () { return operatorRepository_1.parseTags; } });
Object.defineProperty(exports, "loadSolver", { enumerable: true, get: function () { return operatorRepository_1.loadSolver; } });
Object.defineProperty(exports, "loadCorrector", { enumerable: true, get: function () { return operatorRepository_1.loadCorrector; } });
Object.defineProperty(exports, "loadFromModules", { enumerable: true, get: function () { return operatorRepository_1.loadFromModules; } });
Object.defineProperty(exports, "createRuntime", { enumerable: true, get: function () { return operatorRepository_1.loadFromModules; } });
