import { serviceReadinessSchema, type ServiceReadiness } from '../../../web/src/api/service';
import { imageSchema, type Image } from '../../../web/src/api/images';
import {
  replayDetailSchema,
  replayListSchema,
  replayStartedSchema,
  replayTimingsSchema,
  sourceTextSchema,
  type ReplayDetail,
  type ReplaySummary,
  type ReplayTimings,
} from '../../../web/src/api/replays';
import {
  speedTestSchema,
  speedTestStartedSchema,
  type SpeedTest,
  type SpeedTestSource,
} from '../../../web/src/api/speedTests';
import type { HourRange } from '../stack/mockData';
import { responses } from './responses';

const requestTimeoutMillis = 10_000;

export interface StartReplay extends HourRange {
  image: string;
  handler: string;
  coverage?: boolean;
}

export interface Answer {
  status: number;
  /** Absent when the answer has none. */
  body?: unknown;
}

/** What reads a body: a schema of the pages, which `contract/` holds to the same samples as the tool. */
interface Schema<Body> {
  parse: (body: unknown) => Body;
}

/** One tool instance over HTTP. Every request has a timeout, and every answer is kept for the canary search. */
export class ToolApi {
  constructor(readonly url: string) {}

  async startReplay(request: StartReplay): Promise<string> {
    const { id } = await this.post('/replays', request, replayStartedSchema);
    return id;
  }

  replay(id: string): Promise<ReplayDetail> {
    return this.get(`/replays/${id}`, replayDetailSchema);
  }

  async replays(): Promise<ReplaySummary[]> {
    const { replays } = await this.get('/replays', replayListSchema);
    return replays;
  }

  timings(id: string): Promise<ReplayTimings> {
    return this.get(`/replays/${id}/timings`, replayTimingsSchema);
  }

  sourceText(id: string, path: string): Promise<{ path: string; text: string }> {
    return this.get(`/replays/${id}/source/${path}`, sourceTextSchema);
  }

  /** Stop can be refused, so the status is the caller's to judge. */
  stopReplay(id: string): Promise<Answer> {
    return this.request('POST', `/replays/${id}/stop`);
  }

  image(reference: string): Promise<Image> {
    return this.get(`/images/${reference}`, imageSchema);
  }

  async startSpeedTest(source: SpeedTestSource, hour: string): Promise<string> {
    const { id } = await this.post('/pull-tests', { source, hour }, speedTestStartedSchema);
    return id;
  }

  speedTest(id: string): Promise<SpeedTest> {
    return this.get(`/pull-tests/${id}`, speedTestSchema);
  }

  serviceReadiness(): Promise<ServiceReadiness> {
    return this.get('/service/readiness', serviceReadinessSchema);
  }

  async isReady(): Promise<boolean> {
    const { status } = await this.request('GET', '/readiness');
    return status === 204;
  }

  async request(method: string, path: string, json?: unknown): Promise<Answer> {
    const response = await fetch(`${this.url}${path}`, {
      method,
      headers: { accept: 'application/json', 'content-type': 'application/json' },
      body: json === undefined ? undefined : JSON.stringify(json),
      signal: AbortSignal.timeout(requestTimeoutMillis),
    });
    const text = await response.text();
    responses.keep(`${method} ${path}`, response.status, text);
    return { status: response.status, body: text === '' ? undefined : JSON.parse(text) };
  }

  private async get<Body>(path: string, schema: Schema<Body>): Promise<Body> {
    return schema.parse(await this.expect(200, 'GET', path));
  }

  private async post<Body>(path: string, json: unknown, schema: Schema<Body>): Promise<Body> {
    return schema.parse(await this.expect(202, 'POST', path, json));
  }

  private async expect(
    status: number,
    method: string,
    path: string,
    json?: unknown,
  ): Promise<unknown> {
    const answer = await this.request(method, path, json);
    if (answer.status !== status) {
      throw new Error(
        `${method} ${path} answered ${answer.status}, not ${status}: ${JSON.stringify(answer.body)}`,
      );
    }
    return answer.body;
  }
}
