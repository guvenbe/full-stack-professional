#!/usr/bin/env bash
# Build the app images into the local Docker daemon with the tag $IMAGE_TAG (default "local").
#   k8s/scripts/build-images.sh                       # the default set
#   k8s/scripts/build-images.sh amigoscode-api        # just one
# Spring services: Jib (no Dockerfile), only for this machine's CPU architecture.
set -euo pipefail
source "$(dirname "$0")/env.sh"

images=("$@")
[[ ${#images[@]} -eq 0 ]] && images=(amigoscode-api notification-service amigoscode-react amigoscode-angular)

case "$(docker info --format '{{.Architecture}}')" in
  aarch64|arm64) arch=arm64 ;;
  *) arch=amd64 ;;
esac

jib() { # module image
  # The poms list two platforms (arm64 + amd64) for pushing to Docker Hub; a docker
  # daemon holds one platform per tag, so build just ours. -Djib.to.tags overrides the
  # pom's extra "latest" tag.
  (cd "$REPO_ROOT/$1" && mvn -B -q -ntp compile jib:dockerBuild \
      -Djib.from.platforms="linux/$arch" \
      -Djib.to.image="amigoscode/$2:$IMAGE_TAG" -Djib.to.tags="$IMAGE_TAG")
}

for img in "${images[@]}"; do
  log "build amigoscode/$img:$IMAGE_TAG"
  start=$SECONDS
  case "$img" in
    amigoscode-api)       jib backend amigoscode-api ;;
    notification-service) jib notification-service notification-service ;;
    assistant-service)    jib assistant-service assistant-service ;;
    amigoscode-react)
      docker build -q -f "$REPO_ROOT/frontend/react/Dockerfile.nginx" \
        -t "amigoscode/amigoscode-react:$IMAGE_TAG" "$REPO_ROOT/frontend/react" ;;
    amigoscode-angular)
      docker build -q -t "amigoscode/amigoscode-angular:$IMAGE_TAG" "$REPO_ROOT/frontend/angular" ;;
    assistant-corpus)
      docker build -q -f "$K8S_DIR/components/assistant/corpus.Dockerfile" \
        -t "amigoscode/assistant-corpus:$IMAGE_TAG" "$REPO_ROOT/tutorial" ;;
    event-gateway|event-analytics)
      docker build -q -f "$REPO_ROOT/rust/crates/$img/Dockerfile" \
        -t "amigoscode/$img:$IMAGE_TAG" "$REPO_ROOT/rust" ;;
    *) echo "unknown image: $img" >&2; exit 1 ;;
  esac
  size=$(docker image inspect "amigoscode/$img:$IMAGE_TAG" --format '{{.Size}}' | awk '{printf "%.0f MB", $1/1000/1000}')
  echo "    built in $((SECONDS - start))s, $size"
done
