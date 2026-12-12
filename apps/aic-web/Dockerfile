FROM node:22.14.0-alpine AS deps
WORKDIR /app
COPY package.json package-lock.json ./
RUN npm ci --no-audit --no-fund

FROM node:22.14.0-alpine AS build
WORKDIR /app
ENV NEXT_TELEMETRY_DISABLED=1
COPY --from=deps /app/node_modules ./node_modules
COPY . .
RUN npm run build

FROM node:22.14.0-alpine AS runtime
WORKDIR /app
ENV NODE_ENV=production NEXT_TELEMETRY_DISABLED=1
RUN addgroup -S -g 10001 aic && adduser -S -u 10001 -G aic aic
COPY --from=build --chown=aic:aic /app/.next ./.next
COPY --from=build --chown=aic:aic /app/package.json ./package.json
COPY --from=deps --chown=aic:aic /app/node_modules ./node_modules
USER aic
EXPOSE 3000
CMD ["npm", "run", "start"]
