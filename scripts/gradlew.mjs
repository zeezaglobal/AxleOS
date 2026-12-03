// Runs the Gradle wrapper on any OS: npm scripts use cmd.exe on Windows,
// which can't run "./gradlew", so pick gradlew.bat there.
import { spawnSync } from 'node:child_process';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const root = join(dirname(fileURLToPath(import.meta.url)), '..');
const isWindows = process.platform === 'win32';
const wrapper = join(root, isWindows ? 'gradlew.bat' : 'gradlew');

// Quote the path on Windows: with shell: true, a space in the folder name would split it.
const result = spawnSync(isWindows ? `"${wrapper}"` : wrapper, process.argv.slice(2), {
  cwd: root,
  stdio: 'inherit',
  shell: isWindows, // .bat files must be run through cmd.exe
});

process.exit(result.status ?? 1);
