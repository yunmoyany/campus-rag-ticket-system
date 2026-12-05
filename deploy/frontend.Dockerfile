# 校园问答前端镜像：Vite 构建 -> Nginx 静态托管 + /api 反代（含 SSE 不缓冲）
# 构建上下文：frontend/
ARG NODE_IMAGE=node:20-alpine
ARG NPM_REGISTRY=https://registry.npmmirror.com

FROM ${NODE_IMAGE} AS build
ARG NPM_REGISTRY
WORKDIR /build
RUN npm config set registry "$NPM_REGISTRY"
COPY package.json package-lock.json ./
RUN npm ci --no-audit --no-fund
COPY . .
RUN npm run build

FROM nginx:1.27-alpine
ENV TZ=Asia/Shanghai
RUN rm -f /etc/nginx/conf.d/default.conf
COPY nginx.conf /etc/nginx/conf.d/campus-qa.conf
COPY --from=build /build/dist /usr/share/nginx/html
EXPOSE 80
