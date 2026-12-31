FROM node:22-alpine
WORKDIR /app
COPY --chown=node:node package.json server.mjs telemetry.mjs managers-report.mjs ./
USER node
ENV PORT=8080
EXPOSE 8080
CMD ["node","server.mjs"]
