import fs from 'node:fs';
import path from 'node:path';
import {fileURLToPath} from 'node:url';

const scriptDir = path.dirname(fileURLToPath(import.meta.url));
const projectRoot = path.resolve(scriptDir, '..');
const cmakePath = path.join(
  projectRoot,
  'node_modules',
  'sn-plugin-lib',
  'android',
  'src',
  'main',
  'cpp',
  'CMakeLists.txt',
);

if (fs.existsSync(cmakePath)) {
  let cmake = fs.readFileSync(cmakePath, 'utf8');
  let changed = false;

  if (!cmake.includes('project(SupernotePluginNative LANGUAGES C CXX)')) {
    cmake = cmake.replace(
      'cmake_minimum_required(VERSION 3.4.1)',
      'cmake_minimum_required(VERSION 3.4.1)\n\nproject(SupernotePluginNative LANGUAGES C CXX)',
    );
    changed = true;
  }

  if (!/^\s*c\+\+_shared\)?\s*$/m.test(cmake)) {
    cmake = cmake.replace('${log-lib})', '${log-lib}\n        c++_shared)');
    changed = true;
  }

  if (changed) {
    fs.writeFileSync(cmakePath, cmake, 'utf8');
    console.log('Patched Supernote SDK native C++ linkage.');
  } else {
    console.log('Supernote SDK native C++ linkage is already patched.');
  }
} else {
  console.warn('Supernote SDK CMake file was not found; native linkage patch skipped.');
}

// Debug statements left in the published SDK. The first prints URLs, titles and
// note paths to the device log (0.1.x); the second prints a line for every stroke
// on the page (0.2.x).
const debugStatements = [
  ['sdk/utils/VerifyUtils', /^\s*console\.log\('verifyParams', schema, params, options\);\r?\n/m],
  ['model/Element', /^\s*console\.log\('Stroke constructor uuid:', uuid\);\r?\n/m],
];

const sdkRoot = path.join(projectRoot, 'node_modules', 'sn-plugin-lib');
let removed = 0;
for (const [name, statement] of debugStatements) {
  for (const file of [`src/${name}.ts`, `lib/module/${name}.js`]) {
    const sdkPath = path.join(sdkRoot, file);
    if (!fs.existsSync(sdkPath)) continue;
    const original = fs.readFileSync(sdkPath, 'utf8');
    const quiet = original.replace(statement, '');
    if (quiet !== original) {
      fs.writeFileSync(sdkPath, quiet, 'utf8');
      removed += 1;
    }
  }
}

console.log(
  removed > 0
    ? 'Removed Supernote SDK debug logging.'
    : 'Supernote SDK debug logging is already removed.',
);
