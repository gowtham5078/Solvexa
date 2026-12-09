FROM node:22-alpine
WORKDIR /app
COPY --chown=node:node bank-simulator/package.json ./
COPY --chown=node:node bank-simulator/src ./src
USER node
ENV BANK_SIM_PORT=8090
EXPOSE 8090
HEALTHCHECK --interval=30s --timeout=5s --start-period=5s --retries=3 \
    CMD node -e "fetch('http://127.0.0.1:' + (process.env.BANK_SIM_PORT || 8090) + '/health').then(r => process.exit(r.ok ? 0 : 1)).catch(() => process.exit(1))"
CMD ["node", "src/server.mjs"]
