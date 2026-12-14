import { describe, expect, it } from 'vitest';
import { http, HttpResponse } from 'msw';
import { server } from './test/server.js';
import { loginAs } from './test/jwt.js';
import { renderWithProviders, screen, within } from './test/renderWithProviders.jsx';
import Ask, { EXAMPLES } from './Ask.jsx';

const ASSISTANT_API = import.meta.env.VITE_ASSISTANT_API_BASE_URL;
const STREAM = `${ASSISTANT_API}/api/v1/assistant/ask/stream`;

const sources = [
    { index: 1, chapterFile: '05-transactions.html', sectionId: 'rollback', url: '05-transactions.html#rollback',
        title: 'Chapter 5: Transactions, for real › Rollback rules', snippet: '…', cited: true },
    { index: 2, chapterFile: '07-kafka-outbox.html', sectionId: 'outbox', url: '07-kafka-outbox.html#outbox',
        title: 'Chapter 7: Kafka › The Transactional Outbox', snippet: '…', cited: false },
];

const sse = (events) => {
    const text = events.map(([event, data]) => `event:${event}\ndata: ${JSON.stringify(data)}\n\n`).join('');
    const stream = new ReadableStream({
        start(controller) {
            // one event per chunk, like a real stream
            text.split(/(?<=\n\n)/).forEach((c) => controller.enqueue(new TextEncoder().encode(c)));
            controller.close();
        },
    });
    return new HttpResponse(stream, { headers: { 'Content-Type': 'text/event-stream' } });
};

const final = (overrides) => ({
    question: 'q', answer: 'Use rollbackFor [1].', outcome: 'ANSWERED', model: 'claude-opus-5-5',
    llmConfigured: true, sources, ...overrides,
});

const askQuestion = async (user, text = 'How do I roll back?') => {
    await user.type(screen.getByRole('textbox', { name: 'Your question' }), text);
    await user.click(screen.getByRole('button', { name: /ask/i }));
};

describe('<Ask />', () => {
    it('streams the answer and links citations to the tutorial sections', async () => {
        const token = loginAs();
        let auth;
        server.use(http.get(STREAM, ({ request }) => {
            auth = request.headers.get('Authorization');
            return sse([['delta', { text: 'Use ' }], ['delta', { text: 'rollbackFor [1].' }],
                ['sources', final()], ['done', {}]]);
        }));
        const { user } = renderWithProviders(<Ask />, { route: '/ask' });

        await askQuestion(user);

        const answer = await screen.findByTestId('answer-text');
        expect(answer).toHaveTextContent('Use rollbackFor [1].');
        const citation = within(answer).getByRole('link', { name: '[1]' });
        expect(citation).toHaveAttribute('href', `${ASSISTANT_API}/tutorial/05-transactions.html#rollback`);
        expect(auth).toBe(`Bearer ${token}`);

        const listed = await screen.findAllByTestId('source');
        expect(listed).toHaveLength(2);
        expect(listed[0]).toHaveAttribute('data-cited', 'true');
        expect(within(listed[1]).getByRole('link', { name: /Transactional Outbox/ }))
            .toHaveAttribute('href', `${ASSISTANT_API}/tutorial/07-kafka-outbox.html#outbox`);
        expect(screen.queryByTestId('retrieval-only-notice')).not.toBeInTheDocument();
    });

    it('shows a notice when the server has no LLM configured', async () => {
        loginAs();
        server.use(http.get(STREAM, () => sse([
            ['delta', { text: 'passages...' }],
            ['sources', final({ answer: 'passages...', outcome: 'RETRIEVAL_ONLY', model: 'retrieval-only', llmConfigured: false })],
            ['done', {}]])));
        const { user } = renderWithProviders(<Ask />, { route: '/ask' });

        await user.click(screen.getByRole('button', { name: EXAMPLES[0] }));

        expect(await screen.findByTestId('retrieval-only-notice')).toBeInTheDocument();
        expect(screen.getByText(EXAMPLES[0])).toBeInTheDocument();
    });

    it('replaces partial text when Claude refuses mid-stream', async () => {
        loginAs();
        server.use(http.get(STREAM, () => sse([
            ['delta', { text: 'Partial text that must disappear' }],
            ['sources', final({ answer: 'Claude declined to answer this question.', outcome: 'REFUSED', sources: [] })],
            ['done', {}]])));
        const { user } = renderWithProviders(<Ask />, { route: '/ask' });

        await askQuestion(user);

        expect(await screen.findByTestId('refusal-notice')).toBeInTheDocument();
        expect(screen.getByTestId('answer-text')).toHaveTextContent('Claude declined to answer this question.');
        expect(screen.queryByText(/Partial text/)).not.toBeInTheDocument();
    });

    it('shows server error events and HTTP failures', async () => {
        loginAs();
        server.use(http.get(STREAM, () => sse([['error', { message: 'The assistant failed to answer.' }]])));
        const { user } = renderWithProviders(<Ask />, { route: '/ask' });

        await askQuestion(user);
        expect(await screen.findByTestId('ask-error')).toHaveTextContent('The assistant failed to answer.');

        server.use(http.get(STREAM, () => new HttpResponse(null, { status: 503 })));
        await askQuestion(user, 'again?');
        expect(await screen.findByText('The assistant returned HTTP 503')).toBeInTheDocument();
    });

    it('a hallucinated citation stays plain text', async () => {
        loginAs();
        server.use(http.get(STREAM, () => sse([
            ['sources', final({ answer: 'See [1] and [9].' })], ['done', {}]])));
        const { user } = renderWithProviders(<Ask />, { route: '/ask' });

        await askQuestion(user);

        const answer = await screen.findByTestId('answer-text');
        expect(within(answer).getAllByRole('link')).toHaveLength(1);
        expect(answer).toHaveTextContent('See [1] and [9].');
    });
});
