// Talks to assistant-service (default :8082): "ask the course" over Server-Sent Events.
//
// Why not EventSource? The browser's EventSource API can't send headers, and every assistant
// endpoint needs "Authorization: Bearer <jwt>". So we use fetch() and read the response body
// as a stream, parsing the SSE wire format ourselves (it's tiny).

export const ASSISTANT_API_BASE_URL = () => import.meta.env.VITE_ASSISTANT_API_BASE_URL;

/** The service serves the tutorial itself, so a citation url like "05-transactions.html#rollback" opens there. */
export const tutorialUrl = (source) => `${ASSISTANT_API_BASE_URL()}/tutorial/${source.url}`;

/**
 * Splits buffered SSE text into complete events.
 * Wire format: lines "event: name" and "data: ...", one event per blank-line-terminated block.
 * Anything after the last blank line is an incomplete event: returned as `rest` to prepend to
 * the next network chunk (a chunk boundary can fall anywhere, even inside a word).
 */
export const parseSseChunk = (buffer) => {
    const normalised = buffer.replace(/\r\n/g, '\n');
    const blocks = normalised.split('\n\n');
    const rest = blocks.pop();
    const events = [];
    for (const block of blocks) {
        let event = 'message';
        const data = [];
        for (const line of block.split('\n')) {
            if (line.startsWith(':')) continue; // comment / keep-alive
            const colon = line.indexOf(':');
            const field = colon === -1 ? line : line.slice(0, colon);
            let value = colon === -1 ? '' : line.slice(colon + 1);
            if (value.startsWith(' ')) value = value.slice(1);
            if (field === 'event') event = value;
            if (field === 'data') data.push(value);
        }
        if (data.length) events.push({ event, data: data.join('\n') });
    }
    return { events, rest };
};

/**
 * Streams an answer. Callbacks:
 *   onDelta(text)        many times, as Claude types
 *   onSources(response)  once at the end: { answer, outcome, llmConfigured, model, sources: [...] }
 *   onError(message)     the server sent an error event
 * Resolves when the stream ends. Pass an AbortSignal to cancel (e.g. when the page unmounts).
 */
export const streamAnswer = async (question, { onDelta, onSources, onError, signal } = {}) => {
    const url = `${ASSISTANT_API_BASE_URL()}/api/v1/assistant/ask/stream?q=${encodeURIComponent(question)}`;
    const res = await fetch(url, {
        headers: {
            Accept: 'text/event-stream',
            Authorization: `Bearer ${localStorage.getItem('access_token')}`,
        },
        signal,
    });
    if (!res.ok) {
        throw new Error(res.status === 401 ? 'Your session has expired, please log in again.'
            : `The assistant returned HTTP ${res.status}`);
    }

    const reader = res.body.getReader();
    const decoder = new TextDecoder();
    let buffer = '';
    for (;;) {
        const { value, done } = await reader.read();
        if (done) break;
        buffer += decoder.decode(value, { stream: true });
        const { events, rest } = parseSseChunk(buffer);
        buffer = rest;
        for (const { event, data } of events) {
            const payload = JSON.parse(data);
            if (event === 'delta') onDelta?.(payload.text);
            else if (event === 'sources') onSources?.(payload);
            else if (event === 'error') onError?.(payload.message);
        }
    }
};
