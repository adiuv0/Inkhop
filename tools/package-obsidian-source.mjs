import fs from 'node:fs';
import path from 'node:path';
import crypto from 'node:crypto';
import {execFileSync} from 'node:child_process';
import {fileURLToPath} from 'node:url';

const [checkout, stage] = process.argv.slice(2).map(p => path.resolve(p));
if (!checkout || !stage || fs.existsSync(stage)) throw Error('Use a fresh output staging directory.');
const tools = path.dirname(fileURLToPath(import.meta.url));
const repo = path.dirname(tools);
const source = path.join(stage, 'source');
const bundle = path.join(stage, 'bundle');
const hash = file => crypto.createHash('sha256').update(fs.readFileSync(file)).digest('hex');
const json = file => JSON.parse(fs.readFileSync(file, 'utf8'));
const write = (file, text) => { fs.mkdirSync(path.dirname(file), {recursive: true}); fs.writeFileSync(file, text); };
const copy = (from, to) => { fs.mkdirSync(path.dirname(to), {recursive: true}); fs.copyFileSync(from, to); };
const git = (cwd, ...args) => execFileSync('git', ['-C', cwd, ...args], {encoding: 'utf8', maxBuffer: 32 * 1024 * 1024});
const components = [
  {root: checkout, sub: 'viewer'},
  {root: path.join(checkout, 'supernote-typescript'), sub: 'viewer/supernote-typescript'},
];
const notices = ['# Third-party notices', '',
  'The combined compatibility JavaScript is redistributed under GPL-3.0-or-later.',
  'Upstream viewer: MIT; parser: GPL-3.0-or-later; LinkBridge changes: MIT.',
  'Full original licenses and copyright notices are retained in licenses/ and corresponding-source.zip.',
  'The runtime dependency inventory below is a conservative superset of bundled packages; build-only tools remain in the lockfiles.', '',
  '| Component | Version | License |', '|---|---|---|'];
const provenance = {builtAt: new Date().toISOString(), node: process.version, components: [], patches: {}, artifacts: {}};

function copyRuntimePackage(from, to) {
  for (const item of fs.readdirSync(from, {withFileTypes: true})) {
    if (['node_modules', '.git', '.bin'].includes(item.name) || item.isSymbolicLink()) continue;
    const original = path.join(from, item.name), target = path.join(to, item.name);
    if (item.isDirectory()) copyRuntimePackage(original, target);
    else if (item.isFile()) copy(original, target);
  }
}
for (const {root, sub} of components) {
  const destination = path.join(source, sub);
  const files = git(root, 'ls-files', '--cached', '--others', '--exclude-standard', '-z').split('\0').filter(Boolean);
  const fingerprints = {};
  for (const name of files) {
    const from = path.join(root, name);
    if (!fs.statSync(from).isFile()) continue; // parser is added separately, not as a submodule pointer
    copy(from, path.join(destination, name));
    fingerprints[name.replaceAll('\\', '/')] = hash(from);
  }
  // npm's lockfile identifies installed runtime packages, including nested versions.
  // Copy their distributed source and license files, not dev tools or link targets.
  const lock = json(path.join(root, 'package-lock.json'));
  for (const [relative, info] of Object.entries(lock.packages)) {
    if (!relative || info.dev || info.link) continue;
    const packageRoot = path.join(root, relative);
    if (!fs.existsSync(path.join(packageRoot, 'package.json'))) throw Error(`Missing runtime source: ${relative}`);
    copyRuntimePackage(packageRoot, path.join(destination, relative));
    const pkg = json(path.join(packageRoot, 'package.json'));
    const license = typeof pkg.license === 'string' ? pkg.license : JSON.stringify(pkg.license ?? pkg.licenses ?? 'See source license');
    notices.push(`| ${pkg.name} (${sub}) | ${pkg.version} | ${license} |`);
  }
  const pkg = json(path.join(root, 'package.json'));
  provenance.components.push({name: pkg.name, version: pkg.version, upstreamCommit: git(root, 'rev-parse', 'HEAD').trim(),
    upstream: sub === 'viewer' ? 'https://github.com/philips/supernote-obsidian-plugin' : 'https://github.com/philips/supernote-typescript',
    fileSha256: fingerprints});
}
for (const name of ['main.js', 'manifest.json', 'styles.css']) {
  copy(path.join(checkout, name), path.join(bundle, 'plugin', name));
  provenance.artifacts['plugin/' + name] = hash(path.join(checkout, name));
}
for (const name of fs.readdirSync(path.join(tools, 'obsidian-compatibility'))) {
  copy(path.join(tools, 'obsidian-compatibility', name), path.join(bundle, name));
}
for (const name of ['supernote-obsidian-plugin.patch', 'supernote-typescript.patch', 'obsidian-runtime-dependencies.patch', 'parser-runtime-dependencies.patch']) {
  const file = path.join(repo, 'upstream-contributions', name);
  copy(file, path.join(source, 'patches', name));
  provenance.patches[name] = hash(file);
}
copy(path.join(checkout, 'LICENSE'), path.join(bundle, 'licenses/viewer-MIT.txt'));
copy(path.join(checkout, 'supernote-typescript/LICENSE'), path.join(bundle, 'licenses/parser-GPL-3.0.txt'));
copy(path.join(repo, 'LICENSE'), path.join(bundle, 'licenses/LinkBridge-MIT.txt'));
copy(path.join(tools, 'package-obsidian-source.mjs'), path.join(source, 'build-tools/package-obsidian-source.mjs'));
copy(path.join(tools, 'Build-ObsidianCompatibility.ps1'), path.join(source, 'build-tools/Build-ObsidianCompatibility.ps1'));
write(path.join(source, 'BUILD-SOURCE.md'), `# Rebuilding the compatibility viewer

The exact modified source is in viewer/ and viewer/supernote-typescript/.
The latter is included in full; do not initialize a submodule over it.
Use Node.js 22 and npm. From viewer/:

\`\`\`sh
npm ci --ignore-scripts
npm --prefix supernote-typescript ci --ignore-scripts
npm --prefix supernote-typescript run build
npm --prefix supernote-typescript test -- --pool=forks --maxWorkers=2
npm test -- --maxWorkers=2
npm run build
\`\`\`

Output: main.js; install with manifest.json and styles.css. Production dependencies'
distributed source and license files are included under both node_modules trees.
The lockfiles pin build-time tools for npm ci (internet required). Original license
headers remain in source. LinkBridge patches and SHA-256 provenance identify changes.
The standalone LinkBridge packaging helper is included for reference; its complete
repository is https://github.com/adiuv0/LinkBridge.
`);
write(path.join(bundle, 'THIRD-PARTY-NOTICES.md'), notices.join('\n') + '\n');
write(path.join(bundle, 'BUILD-PROVENANCE.json'), JSON.stringify(provenance, null, 2) + '\n');
copy(path.join(bundle, 'BUILD-PROVENANCE.json'), path.join(source, 'BUILD-PROVENANCE.json'));
console.log(`Prepared binaries, licenses, and exact source in ${stage}`);
