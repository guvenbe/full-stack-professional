import { Link, Text } from '@chakra-ui/react';
import { tutorialUrl } from '../../services/assistantClient.js';

/**
 * Renders an answer and turns "[2]" into a link to source 2's tutorial section.
 * A citation to a source that doesn't exist (a hallucinated [7]) stays plain text.
 * We deliberately render text, not HTML: model output never goes into innerHTML.
 */
export default function AnswerText({ text, sources = [] }) {
    const byIndex = new Map(sources.map((s) => [s.index, s]));
    const parts = text.split(/(\[\d+\])/g);
    return (
        <Text whiteSpace="pre-wrap" data-testid="answer-text">
            {parts.map((part, i) => {
                const match = /^\[(\d+)\]$/.exec(part);
                const source = match && byIndex.get(Number(match[1]));
                if (!source) return part;
                return (
                    <Link
                        key={i}
                        href={tutorialUrl(source)}
                        target="_blank"
                        rel="noreferrer"
                        colorPalette="blue"
                        fontWeight="semibold"
                        title={source.title}
                    >
                        [{source.index}]
                    </Link>
                );
            })}
        </Text>
    );
}
