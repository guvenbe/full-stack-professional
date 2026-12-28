# The assistant's knowledge base (the tutorial chapters) packed into a tiny image.
# docker compose bind-mounts ./tutorial instead; a cluster node can't see your laptop's
# folders, so the pod copies the files from this image into an emptyDir at start-up.
#
#   docker build -f k8s/components/assistant/corpus.Dockerfile -t amigoscode/assistant-corpus:local tutorial
FROM busybox:1.38.0
COPY . /corpus
USER 65534
