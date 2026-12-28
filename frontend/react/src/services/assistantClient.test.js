import { describe, expect, it } from 'vitest';
import { http, HttpResponse } from 'msw';
import { server } from '../test/server.js';
import { parseSseChunk, streamAnswer, tutorialUrl } from './assistantClient.js';

const ASSISTANT_API = import.meta.env.VITE_ASSISTANT_API_BASE_URL;

describe('parseSseChunk', () => {
    it('splits complete events and keeps the incomplete tail', () => {
        const { events, rest } = parseSseChunk('event:delta\ndata: {"text":"Hi"}\n\nevent:sources\ndata: {"a"');
        expect(events).toEqual([{ event: 'delta', data: '{"text":"Hi"}' }]);
        expect(rest).toBe('event:sources\ndata: {"a"');
    });

    it('handles CRLF, comments, multi-line data and the default event name', () => {
        const { events, rest } = parseSseChunk(': keep-alive\r\n\r\ndata: line 1\r\ndata: line 2\r\n\r\n');
        expect(events).toEqual([{ event: 'message', data: 'line 1\nline 2' }]);
        expect(rest).toBe('');
    });
});

describe('tutorialUrl', () => {
    it('points at the tutorial served by assistant-service', () => {
        expect(tutorialUrl({ url: '05-transactions.html#rollback' }))
            .toBe(`${ASSISTANT_API}/tutorial/05-transactions.html#rollback`);
    });
});

describe('streamAnswer', () => {
    it('sends the bearer token and reassembles events split across network chunks', async () => {
        localStorage.setItem('access_token', 'tok123');
        let auth;
        let query;
        server.use(http.get(`${ASSISTANT_API}/api/v1/assistant/ask/stream`, ({ request }) => {
            auth = request.headers.get('Authorization');
            query = new URL(request.url).searchParams.get('q');
            const chunks = ['event:delta\ndata: {"te', 'xt":"Hel"}\n\nevent:delta\ndata: {"text":"lo"}\n', '\nevent:done\ndata: {}\n\n'];
            const stream = new ReadableStream({
                start(controller) {
                    chunks.forEach((c) => controller.enqueue(new TextEncoder().encode(c)));
                    controller.close();
                },
            });
            return new HttpResponse(stream, { headers: { 'Content-Type': 'text/event-stream' } });
        }));
        const deltas = [];

        await streamAnswer('what & why?', { onDelta: (d) => deltas.push(d) });

        expect(auth).toBe('Bearer tok123');
        expect(query).toBe('what & why?');
        expect(deltas).toEqual(['Hel', 'lo']);
    });

    it('turns HTTP errors into readable messages', async () => {
        server.use(http.get(`${ASSISTANT_API}/api/v1/assistant/ask/stream`, () => new HttpResponse(null, { status: 401 })));
        await expect(streamAnswer('q')).rejects.toThrow('session has expired');
    });
});
