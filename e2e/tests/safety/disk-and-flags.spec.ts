import { expect, test } from '@playwright/test';
import { busyHours } from '../../src/data';
import { tags } from '../../src/planted';
import { inFlight } from '../../src/replays';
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

/** The command lines of the JVMs alive in a tool's container, each as its list of arguments. */
async function javaCommandLines(service: string): Promise<string[][]> {
  const lines = await inService(service, [
    'sh',
    '-c',
    'for line in /proc/[0-9]*/cmdline; do tr "\\0" " " < "$line"; echo; done',
  ]);
  return lines
    .split('\n')
    .map((line) => line.trim().split(' '))
    .filter(([program]) => program?.endsWith('java'));
}

test('the tool and the replay JVMs run with every data-safety flag and nothing that turns heap dumps on', async () => {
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
    (timings) => new Set(inFlight(timings).map((attempt) => attempt.instance)).size === 2,
  );

  const jvms = (await Promise.all(toolServices.map(javaCommandLines))).flat();

  const mainClasses = jvms.map((jvm) => jvm.find((argument) => argument.endsWith('.Main')));
  expect(mainClasses.sort()).toEqual([
    'replay.engine.Main',
    'replay.engine.Main',
    'replay.tool.Main',
    'replay.tool.Main',
  ]);
  for (const jvm of jvms) {
    expect(safetyFlags.filter((flag) => !jvm.includes(flag))).toEqual([]);
    expect(jvm.filter((argument) => argument.includes('HeapDump'))).toEqual([
      '-XX:-HeapDumpOnOutOfMemoryError',
    ]);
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
