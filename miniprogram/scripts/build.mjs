#!/usr/bin/env node
// 构建：core/*.ts → src/core/*.js（小程序直接 require），再把 data/*.json 生成小程序数据模块。
// 生成物提交进仓库，保证微信开发者工具打开即可运行；`npm test` 会先重建。
import { spawnSync } from 'node:child_process';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const root = join(dirname(fileURLToPath(import.meta.url)), '..');

function run(cmd, args) {
  const res = spawnSync(cmd, args, { cwd: root, stdio: 'inherit', shell: process.platform === 'win32' });
  if (res.status !== 0) process.exit(res.status ?? 1);
}

const tsc = join(root, 'node_modules', '.bin', process.platform === 'win32' ? 'tsc.cmd' : 'tsc');
run(tsc, ['-p', 'tsconfig.json']);
run(process.execPath, [join(root, 'scripts', 'gen-data.mjs')]);
