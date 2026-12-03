FROM node:22-alpine
WORKDIR /app
COPY package.json ./
RUN npm install --omit=dev --no-audit --no-fund
COPY src ./src
EXPOSE 7400
HEALTHCHECK --interval=10s --timeout=3s CMD wget -qO- http://127.0.0.1:7400/lab/salud || exit 1
CMD ["node", "src/servidor.mjs"]
