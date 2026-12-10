import { describe, expect, it } from 'vitest';
import { resolveProgress } from './recordingProgress';
import type { JobView, RecordingDetail } from '../types';

/** Nur die Felder, die resolveProgress liest – der Rest bleibt leer. */
function detail(over: {
  status: string;
  aiAnalysis?: boolean;
  jobs?: Partial<JobView>[];
  hasTranscript?: boolean;
  summaryDone?: boolean;
}): RecordingDetail {
  return {
    recording: { status: over.status, aiAnalysis: over.aiAnalysis ?? true, discardReason: null },
    segments: over.hasTranscript ? [{ hasTranscript: true }] : [],
    summaries: over.summaryDone ? [{ status: 'DONE', markdown: '# ok' }] : [],
    jobs: (over.jobs ?? []).map((j) => ({
      status: 'PENDING',
      immediate: false,
      transcribeOnly: false,
      attempts: 1,
      maxAttempts: 3,
      lastError: null,
      startedAt: null,
      ...j,
    })),
    participants: [],
  } as unknown as RecordingDetail;
}

const states = (d: RecordingDetail) => resolveProgress(d, null).steps.map((s) => s.state);

describe('resolveProgress', () => {
  it('is quiet once the summary is done', () => {
    const p = resolveProgress(detail({ status: 'DONE', hasTranscript: true, summaryDone: true }), null);
    expect(p.steps.map((s) => s.state)).toEqual(['done', 'done', 'done']);
    expect(p.next).toBeNull();
  });

  it('names the processing window and offers to process now', () => {
    const info = { windowStart: '20:00', windowEnd: '06:00', windowOpen: false };
    const p = resolveProgress(detail({ status: 'RECORDED', jobs: [{ status: 'PENDING' }] }), info);
    expect(p.next?.textKey).toBe('recordingProgress.waitingWindowAt');
    expect(p.next?.vars).toEqual({ start: '20:00', end: '06:00' });
    expect(p.next?.primary?.action).toBe('process');
  });

  it('shows a running analysis without actions', () => {
    const d = detail({ status: 'PROCESSING', hasTranscript: true, jobs: [{ status: 'RUNNING' }] });
    expect(states(d)).toEqual(['done', 'done', 'running']);
    expect(resolveProgress(d, null).next?.primary).toBeNull();
  });

  it('reports a failure after the transcript with the error', () => {
    const d = detail({
      status: 'FAILED',
      hasTranscript: true,
      jobs: [{ status: 'FAILED', attempts: 3, lastError: 'LLM timeout' }],
    });
    const p = resolveProgress(d, null);
    expect(p.steps.map((s) => s.state)).toEqual(['done', 'done', 'failed']);
    expect(p.next?.textKey).toBe('recordingProgress.failedAfterTranscript');
    expect(p.next?.detail).toBe('LLM timeout');
  });

  it('skips transcript and summary when AI analysis is off', () => {
    const d = detail({ status: 'DONE', aiAnalysis: false });
    expect(states(d)).toEqual(['done', 'skipped', 'skipped']);
    expect(resolveProgress(d, null).next?.textKey).toBe('recordingProgress.aiOff');
  });
});
