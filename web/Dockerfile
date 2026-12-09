FROM node:25-alpine AS deps
WORKDIR /app
COPY package.json package-lock.json ./
RUN npm ci

FROM node:25-alpine AS build
WORKDIR /app
ENV NEXT_TELEMETRY_DISABLED=1
# Image prod không được ra mà thiếu trình soạn Sân khấu Khối: copy-stage.mjs lỗi khi không có gói khớp stage.lock.json.
ENV STAGE_REQUIRED=1
# Cũng không ra image mà thiếu trình soạn Sân khấu Bé: copy-jr.mjs lỗi khi không có gói khớp jr.lock.json (phải tải gói lên `url` của lock trước khi deploy).
ENV JR_REQUIRED=1
COPY --from=deps /app/node_modules ./node_modules
COPY . .
RUN npm run build

# Chỉ chép output standalone (server.js + node_modules tối thiểu), không chép mã nguồn.
# HOSTNAME phải là 0.0.0.0: với 127.0.0.1, Next 16 coi URL rewrite của src/proxy.ts là host
# ngoài (localhost ≠ 127.0.0.1) và proxy lại chính nó, mọi trang ra 404.
FROM node:25-alpine
WORKDIR /app
ENV NODE_ENV=production \
    NEXT_TELEMETRY_DISABLED=1 \
    PORT=3000 \
    HOSTNAME=0.0.0.0
COPY --from=build --chown=node:node /app/.next/standalone ./
COPY --from=build --chown=node:node /app/.next/static ./.next/static
COPY --from=build --chown=node:node /app/public ./public
USER node
EXPOSE 3000
CMD ["node", "server.js"]
