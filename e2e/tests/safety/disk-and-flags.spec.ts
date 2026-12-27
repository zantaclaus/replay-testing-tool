import { expect, test } from '@playwright/test';
import { mainClassOf, runningJvms, type Jvm } from '../../src/jvms';
import { instancesThatSaved, stopped, threeDayReplay, whileRunning } from '../../src/replays';
import { inService, toolServices } from '../../src/stack/compose';
import { tool1 } from '../../src/tools';

const safetyFlags = [
  '-XX:-HeapDumpOnOutOfMemoryError',
  '-XX:+ExitOnOutOfMemoryError',
  '-XX:+DisableAttachMechanism',
  '-XX:-CreateCoredumpOnCrash',
  '-XX:ErrorFile=/dev/null',
  '-XX:-UsePerfData',
];

/** Every JVM of the stack while both instances replay hours. */
async function jvmsWhileReplaying(): Promise<Jvm[]> {
  const id = await tool1.startReplay(threeDayReplay);
  try {
    await whileRunning(
      'an hour saved by each instance',
      tool1,
      id,
      (timings) => instancesThatSaved(timings).size === 2,
    );
    return await runningJvms();
  } finally {
    await stopped(tool1, id);
  }
}

test('the tool and the replay JVMs run with every data-safety flag, may write no core file, and nothing turns heap dumps on', async () => {
  const jvms = await jvmsWhileReplaying();

  expect(jvms.map(mainClassOf).sort()).toEqual([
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
