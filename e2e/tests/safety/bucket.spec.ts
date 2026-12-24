import {
  DeleteObjectCommand,
  GetObjectCommand,
  ListObjectsV2Command,
  PutObjectCommand,
  S3Client,
} from '@aws-sdk/client-s3';
import { expect, test } from '@playwright/test';
import { inService } from '../../src/stack/compose';
import { stack } from '../../src/stack/stack';

const settingOfTool = async (variable: string) =>
  (await inService('tool-1', ['printenv', variable])).trim();

/** A client that signs as the tool does: with the keys its container was started with. */
async function toolsBucket(): Promise<{ client: S3Client; bucket: string }> {
  const client = new S3Client({
    endpoint: stack.bucket,
    region: 'us-east-1',
    forcePathStyle: true,
    credentials: {
      accessKeyId: await settingOfTool('BUCKET_ACCESS_KEY'),
      secretAccessKey: await settingOfTool('BUCKET_SECRET_KEY'),
    },
    requestHandler: { requestTimeout: 10_000, connectionTimeout: 5_000 },
    maxAttempts: 1,
  });
  return { client, bucket: await settingOfTool('BUCKET_NAME') };
}

async function firstExportFile(client: S3Client, bucket: string): Promise<string> {
  const listed = await client.send(new ListObjectsV2Command({ Bucket: bucket, MaxKeys: 10 }));
  const file = listed.Contents?.find(({ Key }) => Key?.endsWith('.parquet'))?.Key;
  if (file === undefined) throw new Error('the bucket lists no export file');
  return file;
}

test("the tool's bucket user can read the recorded runs", async () => {
  const { client, bucket } = await toolsBucket();

  const file = await firstExportFile(client, bucket);
  const read = await client.send(
    new GetObjectCommand({ Bucket: bucket, Key: file, Range: 'bytes=0-3' }),
  );

  expect(await read.Body?.transformToString()).toBe('PAR1');
});

test("the tool's bucket user can neither write nor delete in the bucket", async () => {
  const { client, bucket } = await toolsBucket();
  const file = await firstExportFile(client, bucket);

  const [put, deleted] = await Promise.allSettled([
    client.send(new PutObjectCommand({ Bucket: bucket, Key: 'written-by-the-tool', Body: 'x' })),
    client.send(new DeleteObjectCommand({ Bucket: bucket, Key: file })),
  ]);

  expect(put).toMatchObject({ status: 'rejected', reason: { name: 'AccessDenied' } });
  expect(deleted).toMatchObject({ status: 'rejected', reason: { name: 'AccessDenied' } });
  const kept = await client.send(new ListObjectsV2Command({ Bucket: bucket, Prefix: file }));
  expect(kept.KeyCount).toBe(1);
});
