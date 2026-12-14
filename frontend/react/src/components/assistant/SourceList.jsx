import { Badge, HStack, Link, List, Stack, Text } from '@chakra-ui/react';
import { tutorialUrl } from '../../services/assistantClient.js';

/** The numbered sources under an answer; the ones the answer actually cited come first and bold. */
export default function SourceList({ sources }) {
    if (!sources?.length) return null;
    return (
        <Stack gap="1" mt="3" data-testid="sources">
            <Text textStyle="xs" color="fg.muted" fontWeight="semibold">Sources</Text>
            <List.Root as="ol" gap="1" ps="0" listStyle="none">
                {sources.map((s) => (
                    <List.Item key={s.index} data-testid="source" data-cited={s.cited}>
                        <HStack gap="2" align="baseline">
                            <Badge variant={s.cited ? 'solid' : 'outline'} colorPalette="blue">{s.index}</Badge>
                            <Link href={tutorialUrl(s)} target="_blank" rel="noreferrer"
                                  fontWeight={s.cited ? 'semibold' : 'normal'} textStyle="sm">
                                {s.title}
                            </Link>
                        </HStack>
                    </List.Item>
                ))}
            </List.Root>
        </Stack>
    );
}
