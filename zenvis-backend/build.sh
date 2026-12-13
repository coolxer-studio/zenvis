#!/bin/bash
set -eo pipefail

docker_build() {
    local build_args=()
    local build_help
    build_help="$(docker build --help 2>&1 || true)"
    if [[ "${build_help}" == *--provenance* && "${build_help}" == *--sbom* ]]; then
        build_args+=(--provenance=false --sbom=false)
    fi
    if [ ${#build_args[@]} -eq 0 ]; then
        docker build "$@"
    else
        docker build "${build_args[@]}" "$@"
    fi
}

push_image() {
    local image="$1"
    if docker push "${image}"; then
        return 0
    fi

    if ! command -v skopeo >/dev/null 2>&1; then
        echo "docker push 失败，且未安装 skopeo，无法回退推送: ${image}" >&2
        return 1
    fi

    echo "docker push 失败，尝试使用 skopeo 推送 Docker v2 清单: ${image}" >&2
    local authfile="${DOCKER_CONFIG:-${HOME}/.docker}/config.json"
    if [ -f "${authfile}" ]; then
        skopeo copy --quiet --format v2s2 --dest-authfile "${authfile}" \
            "docker-daemon:${image}" "docker://${image}"
    else
        skopeo copy --quiet --format v2s2 \
            "docker-daemon:${image}" "docker://${image}"
    fi
}

IMAGE_NAME="crpi-4pdi7kz96g4v0tg3.cn-beijing.personal.cr.aliyuncs.com/coolxer-studio/zenvis-backend"
DATE_TAG=$(date +%Y%m%d)
PUSH_IMAGE="${PUSH_IMAGE:-false}"
REQUESTED_ZENVIS_VERSION="${ZENVIS_VERSION:-}"
REQUESTED_PUSH_IMAGE="${PUSH_IMAGE:-}"

# 读取 ZENVIS_VERSION：优先 deploy/.env，回退 deploy/.env.example
SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
ENV_FILE="${SCRIPT_DIR}/../deploy/.env"
ENV_EXAMPLE="${SCRIPT_DIR}/../deploy/.env.example"

if [ -f "$ENV_FILE" ]; then
    set -a; source "$ENV_FILE"; set +a
elif [ -f "$ENV_EXAMPLE" ]; then
    set -a; source "$ENV_EXAMPLE"; set +a
fi

ZENVIS_VERSION="${REQUESTED_ZENVIS_VERSION:-${ZENVIS_VERSION:-}}"
PUSH_IMAGE="${REQUESTED_PUSH_IMAGE:-${PUSH_IMAGE:-false}}"
IMAGE_TAG="${ZENVIS_VERSION:-1.0.0}"

# 同步 pom.xml 中项目自身的 <version> 为 IMAGE_TAG
# 安全方式：精确匹配 <artifactId>zenvis-backend</artifactId> 之后的那个 <version>
CURRENT_POM_VERSION=$(perl -ne 'if (/<artifactId>zenvis-backend<\/artifactId>/) { $next = 1; next } if ($next && /<version>(.*?)<\/version>/) { print "$1"; exit }' "${SCRIPT_DIR}/pom.xml")
if [ -z "$CURRENT_POM_VERSION" ]; then
    echo "警告: 未能解析 pom.xml 中项目版本号，跳过自动同步"
elif [ "$CURRENT_POM_VERSION" != "$IMAGE_TAG" ]; then
    TARGET_VERSION="$IMAGE_TAG" perl -i -pe 'if (/<artifactId>zenvis-backend<\/artifactId>/) { $skip = 1; next } if ($skip && /<version>.*?<\/version>/) { s/<version>.*?<\/version>/<version>$ENV{TARGET_VERSION}<\/version>/; $skip = 0 }' "${SCRIPT_DIR}/pom.xml"
    echo "已同步 pom.xml 项目版本 : ${CURRENT_POM_VERSION} → ${IMAGE_TAG}"
fi

echo "========== 开始构建 zenvis-backend (版本 ${IMAGE_TAG}) =========="

# 检测系统架构
ARCH=$(uname -m)
echo "检测到系统架构: ${ARCH}"

# 根据架构确定基础镜像
if [ "$ARCH" = "arm64" ]; then
    BASE_IMAGE_ARCH="arm64"
elif [ "$ARCH" = "x86_64" ]; then
    BASE_IMAGE_ARCH="amd64"
else
    echo "不支持的架构: ${ARCH}"
    exit 1
fi

echo "1. 执行 Maven 打包..."
if ! mvn clean package -DskipTests -f "${SCRIPT_DIR}/pom.xml"; then
    echo "Maven 打包失败!"
    exit 1
fi

echo "2. Maven 打包成功!"

echo "3. 构建 Docker 镜像 (架构: ${BASE_IMAGE_ARCH})..."
if ! docker_build \
    --build-arg BASE_IMAGE_ARCH=${BASE_IMAGE_ARCH} \
    -t ${IMAGE_NAME}:${IMAGE_TAG}-${BASE_IMAGE_ARCH} \
    -t ${IMAGE_NAME}:${DATE_TAG}-${BASE_IMAGE_ARCH} \
    "${SCRIPT_DIR}"; then
    echo "Docker 构建失败!"
    exit 1
fi

echo "4. Docker 镜像构建成功!"
echo "镜像名称: ${IMAGE_NAME}:${IMAGE_TAG}-${BASE_IMAGE_ARCH}"
echo "日期标签: ${IMAGE_NAME}:${DATE_TAG}-${BASE_IMAGE_ARCH}"
echo "架构: ${BASE_IMAGE_ARCH}"

if [ "${PUSH_IMAGE}" = "true" ]; then
    echo "5. 推送镜像到 Docker Registry..."
    push_image "${IMAGE_NAME}:${IMAGE_TAG}-${BASE_IMAGE_ARCH}"
    push_image "${IMAGE_NAME}:${DATE_TAG}-${BASE_IMAGE_ARCH}"
    echo "6. 镜像推送成功!"
else
    echo "5. 跳过镜像推送 (PUSH_IMAGE=false)"
fi
