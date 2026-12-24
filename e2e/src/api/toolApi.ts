import { responses } from './responses';
import type {
  Image,
  ReplayDetail,
  ReplaySummary,
  ReplayTimings,
  ServiceReadiness,
  SpeedTest,
  StartReplay,
} from './types';

const requestTimeoutMillis = 10_000;

export interface Answer<Body> {
  status: number;
  body: Body;
}

/** One tool instance over HTTP. Every request has a timeout, and every answer is kept for the canary search. */
export class ToolApi {
  constructor(readonly url: string) {}

  async startReplay(request: StartReplay): Promise<string> {
    const { id } = await this.expect<{ id: string }>(202, 'POST', '/replays', request);
    return id;
  }

  replay(id: string): Promise<ReplayDetail> {
    return this.expect(200, 'GET', `/replays/${id}`);
  }

  async replays(): Promise<ReplaySummary[]> {
    const { replays } = await this.expect<{ replays: ReplaySummary[] }>(200, 'GET', '/replays');
    return replays;
  }

  timings(id: string): Promise<ReplayTimings> {
    return this.expect(200, 'GET', `/replays/${id}/timings`);
  }

  sourceText(id: string, path: string): Promise<{ path: string; text: string }> {
    return this.expect(200, 'GET', `/replays/${id}/source/${path}`);
  }

  /** Stop can be refused, so the status is the caller's to judge. */
  stopReplay(id: string): Promise<Answer<unknown>> {
    return this.request('POST', `/replays/${id}/stop`);
  }

  image(reference: string): Promise<Image> {
    return this.expect(200, 'GET', `/images/${reference}`);
  }

  async startSpeedTest(source: SpeedTest['source'], hour: string): Promise<string> {
    const { id } = await this.expect<{ id: string }>(202, 'POST', '/pull-tests', { source, hour });
    return id;
  }

  speedTest(id: string): Promise<SpeedTest> {
    return this.expect(200, 'GET', `/pull-tests/${id}`);
  }

  serviceReadiness(): Promise<ServiceReadiness> {
    return this.expect(200, 'GET', '/service/readiness');
  }

  async isReady(): Promise<boolean> {
    const { status } = await this.request('GET', '/readiness');
    return status === 204;
  }

  async request<Body>(method: string, path: string, json?: unknown): Promise<Answer<Body>> {
    const response = await fetch(`${this.url}${path}`, {
      method,
      headers: { accept: 'application/json', 'content-type': 'application/json' },
      body: json === undefined ? undefined : JSON.stringify(json),
      signal: AbortSignal.timeout(requestTimeoutMillis),
    });
    const text = await response.text();
    responses.keep(`${method} ${path}`, response.status, text);
    return { status: response.status, body: (text === '' ? undefined : JSON.parse(text)) as Body };
  }

  private async expect<Body>(
    status: number,
    method: string,
    path: string,
    json?: unknown,
  ): Promise<Body> {
    const answer = await this.request<Body>(method, path, json);
    if (answer.status !== status) {
      throw new Error(
        `${method} ${path} answered ${answer.status}, not ${status}: ${JSON.stringify(answer.body)}`,
      );
    }
    return answer.body;
  }
}
