FROM node:24-alpine AS build
WORKDIR /workspace

COPY package.json package-lock.json ./
COPY apps/web/package.json ./apps/web/package.json
COPY services/identity-tenant/package.json ./services/identity-tenant/package.json
COPY services/store-config/package.json ./services/store-config/package.json
COPY services/service-registry/package.json ./services/service-registry/package.json
RUN npm ci --workspace @vengaveci/web --include-workspace-root=false

COPY apps/web ./apps/web
RUN npm run build --workspace @vengaveci/web

FROM node:24-alpine AS runtime
ENV NODE_ENV=production \
    BFF_HOST=0.0.0.0 \
    BFF_PORT=5174
WORKDIR /app
COPY --from=build --chown=node:node /workspace/apps/web/server.mjs ./server.mjs
COPY --from=build --chown=node:node /workspace/apps/web/dist ./dist
USER node
EXPOSE 5174
HEALTHCHECK --interval=30s --timeout=3s --start-period=10s --retries=3 \
  CMD node -e "fetch('http://127.0.0.1:5174/healthz').then(r=>process.exit(r.ok?0:1)).catch(()=>process.exit(1))"
CMD ["node", "server.mjs"]
