# dev: Vite dev server with hot reload (used by docker compose).
FROM node:22-alpine AS dev
WORKDIR /app
COPY package.json package-lock.json ./
RUN npm ci
COPY . .
EXPOSE 5173
CMD ["npm", "run", "dev"]

# build: static production bundle.
FROM dev AS build
RUN npm run build

# prod: static files served by nginx (phase 6 deploys dist/ to S3 + CloudFront instead).
FROM nginx:1.29-alpine AS prod
COPY nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=build /app/dist /usr/share/nginx/html
EXPOSE 80
