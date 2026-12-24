import { expect, test } from '@playwright/test';
import { busyHours } from '../../src/data';
import { tags } from '../../src/planted';
import { instancesInFlight } from '../../src/replays';
import { inService, toolServices } from '../../src/stack/compose';
import { tool1 } from '../../src/tools';
import { until } from '../../src/until';

const safetyFlags = [
  '-XX:-HeapDumpOnOutOfMemoryError',
  '-XX:+ExitOnOutOfMemoryError',
  '-XX:+DisableAttachMechanism',
  '-XX:-CreateCoredumpOnCrash',
  '-XX:ErrorFile=/dev/null',
  '-XX:-UsePerfData',
];

interface Jvm {
  commandLine: string[];
  /** The largest core file the process may write, as the limit it can raise itself and the one it cannot: `0 0`. */
  coreLimits: string;
}

/** The JVMs alive in a tool's container. */
async function jvmsOf(service: string): Promise<Jvm[]> {
  const processes = await inService(service, [
    'sh',
    '-c',
    `for process in /proc/[0-9]*; do
       echo "$(grep 'Max core file size' $process/limits | tr -s ' ' | cut -d ' ' -f 5,6) $(tr '\\0' ' ' < $process/cmdline)"
     done 2>/dev/null`,
  ]);
  return processes
    .split('\n')
    .map((line) => line.trim().split(' '))
    .filter(([, , program]) => program?.endsWith('java'))
    .map(([soft, hard, ...commandLine]) => ({ commandLine, coreLimits: `${soft} ${hard}` }));
}

test('the tool and the replay JVMs run with every data-safety flag, may write no core file, and nothing turns heap dumps on', async () => {
  const id = await tool1.startReplay({
    image: tags.v1,
    handler: 'allocate-order',
    from: busyHours.from,
    to: busyHours.to,
    lanes: 1,
  });
  await until(
    'hours in flight on both instances',
    30_000,
    () => tool1.timings(id),
    (timings) => instancesInFlight(timings).size === 2,
  );

  const jvms = (await Promise.all(toolServices.map(jvmsOf))).flat();

  const mainClasses = jvms.map((jvm) =>
    jvm.commandLine.find((argument) => argument.endsWith('.Main')),
  );
  expect(mainClasses.sort()).toEqual([
    'replay.engine.Main',
    'replay.engine.Main',
    'replay.tool.Main',
    'replay.tool.Main',
  ]);
  for (const jvm of jvms) {
    expect(safetyFlags.filter((flag) => !jvm.commandLine.includes(flag))).toEqual([]);
    expect(jvm.commandLine.filter((argument) => argument.includes('HeapDump'))).toEqual([
      '-XX:-HeapDumpOnOutOfMemoryError',
    ]);
    // HotSpot's own flag covers the crashes it handles. A signal it leaves to the kernel, SIGABRT from native code
    // for one, would still dump the process's memory, and the recorded runs in it.
    expect(jvm.coreLimits).toBe('0 0');
  }
});

for (const service of toolServices) {
  test(`${service} has written no file but the images in its cache`, async () => {
    // The tool runs as its own user and owns nothing in its image, so every file of that user was written by the
    // tool or its replay JVM. The cache is a volume: -xdev keeps find on the container's own layer. Root reads every
    // folder.
    const written = await inService(
      service,
      ['find', '/', '-xdev', '-type', 'f', '-user', 'replay'],
      'root',
    );
    const cached = await inService(service, ['find', '/var/cache/replay/images', '-type', 'f']);

    const imageFile =
      /^\/var\/cache\/replay\/images\/sha256-[0-9a-f]{64}\/(manifest\.json|jars\/[^/]+\.jar|sources\/.+)$/;
    const cachedFiles = cached.trim().split('\n');
    expect(written).toBe('');
    expect(cachedFiles.length).toBeGreaterThan(1);
    expect(cachedFiles.filter((file) => !imageFile.test(file))).toEqual([]);
  });
}
