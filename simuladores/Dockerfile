FROM node:22-alpine
WORKDIR /app
COPY package.json ./
COPY datos ./datos
COPY src ./src
USER node
EXPOSE 7000 7001 7002 7101 7102 7201 7301
HEALTHCHECK --interval=10s --timeout=3s CMD wget -qO- http://127.0.0.1:7000/simuladores/api/salud || exit 1
CMD ["node", "src/index.mjs"]
