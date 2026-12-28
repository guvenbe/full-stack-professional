import { useEffect, useRef, useState } from 'react';
import {
    Alert,
    Box,
    Button,
    Card,
    Flex,
    HStack,
    Heading,
    Spinner,
    Stack,
    Text,
    Textarea,
} from '@chakra-ui/react';
import { FiSend } from 'react-icons/fi';
import SidebarWithHeader from './components/shared/SideBar.jsx';
import AnswerText from './components/assistant/AnswerText.jsx';
import SourceList from './components/assistant/SourceList.jsx';
import { streamAnswer } from './services/assistantClient.js';

export const EXAMPLES = [
    'How do I make a checked exception roll back the transaction?',
    'Why do we need the transactional outbox?',
    'How does hybrid search combine vector and keyword results?',
];

const Turn = ({ turn }) => (
    <Stack gap="2" data-testid="turn">
        <Flex justify="flex-end">
            <Box bg="blue.solid" color="blue.contrast" px="4" py="2" rounded="lg" maxW="80%">
                <Text whiteSpace="pre-wrap">{turn.question}</Text>
            </Box>
        </Flex>
        <Card.Root variant="outline" size="sm">
            <Card.Body>
                {turn.notice === 'retrieval-only' && (
                    <Alert.Root status="info" mb="3" size="sm" data-testid="retrieval-only-notice">
                        <Alert.Indicator />
                        <Alert.Title>
                            Claude isn't configured on the server, so these are the most relevant course passages.
                        </Alert.Title>
                    </Alert.Root>
                )}
                {turn.notice === 'refused' && (
                    <Alert.Root status="warning" mb="3" size="sm" data-testid="refusal-notice">
                        <Alert.Indicator />
                        <Alert.Title>Claude declined this one. Try asking about the course material.</Alert.Title>
                    </Alert.Root>
                )}
                {turn.error ? (
                    <Alert.Root status="error" size="sm" data-testid="ask-error">
                        <Alert.Indicator />
                        <Alert.Title>{turn.error}</Alert.Title>
                    </Alert.Root>
                ) : turn.answer ? (
                    <AnswerText text={turn.answer} sources={turn.sources} />
                ) : (
                    <HStack color="fg.muted"><Spinner size="sm" /><Text>Searching the course…</Text></HStack>
                )}
                <SourceList sources={turn.sources} />
            </Card.Body>
        </Card.Root>
    </Stack>
);

export default function Ask() {
    const [turns, setTurns] = useState([]);
    const [question, setQuestion] = useState('');
    const [busy, setBusy] = useState(false);
    const abortRef = useRef(null);

    useEffect(() => () => abortRef.current?.abort(), []);

    const update = (id, patch) =>
        setTurns((all) => all.map((t) => (t.id === id ? { ...t, ...(typeof patch === 'function' ? patch(t) : patch) } : t)));

    const ask = async (text) => {
        const q = text.trim();
        if (!q || busy) return;
        const id = Date.now() + Math.random();
        setTurns((all) => [...all, { id, question: q, answer: '', sources: [] }]);
        setQuestion('');
        setBusy(true);
        const controller = new AbortController();
        abortRef.current = controller;
        try {
            await streamAnswer(q, {
                signal: controller.signal,
                onDelta: (delta) => update(id, (t) => ({ answer: t.answer + delta })),
                onSources: (res) => update(id, {
                    // the final answer wins: on a refusal it REPLACES the partial streamed text
                    answer: res.answer,
                    sources: res.sources,
                    notice: res.outcome === 'REFUSED' ? 'refused' : res.llmConfigured ? null : 'retrieval-only',
                }),
                onError: (message) => update(id, { error: message }),
            });
        } catch (e) {
            if (e.name !== 'AbortError') update(id, { error: e.message });
        } finally {
            setBusy(false);
        }
    };

    return (
        <SidebarWithHeader>
            <Stack gap="6" maxW="4xl">
                <Box>
                    <Heading as="h1" size="2xl">Ask the course</Heading>
                    <Text color="fg.muted">
                        Answers come from the tutorial chapters, with numbered links to the sections they used.
                    </Text>
                </Box>

                {turns.length === 0 && (
                    <HStack wrap="wrap" gap="2" data-testid="examples">
                        {EXAMPLES.map((e) => (
                            <Button key={e} size="sm" variant="outline" onClick={() => ask(e)}>{e}</Button>
                        ))}
                    </HStack>
                )}

                <Stack gap="6" aria-live="polite">
                    {turns.map((t) => <Turn key={t.id} turn={t} />)}
                </Stack>

                <Box as="form" onSubmit={(e) => { e.preventDefault(); ask(question); }}>
                    <Stack gap="2">
                        <Textarea
                            aria-label="Your question"
                            placeholder="Ask anything about the course…"
                            value={question}
                            maxLength={1000}
                            onChange={(e) => setQuestion(e.target.value)}
                            onKeyDown={(e) => {
                                if (e.key === 'Enter' && !e.shiftKey) { e.preventDefault(); ask(question); }
                            }}
                        />
                        <Flex justify="flex-end">
                            <Button type="submit" colorPalette="blue" loading={busy} disabled={!question.trim()}>
                                <FiSend /> Ask
                            </Button>
                        </Flex>
                    </Stack>
                </Box>
            </Stack>
        </SidebarWithHeader>
    );
}
