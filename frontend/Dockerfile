FROM node:24.13.0-alpine AS build
WORKDIR /app
COPY package.json package-lock.json ./
RUN npm ci --no-audit --no-fund
COPY . .
ARG VERIFIAI_UI_PREFERENCE_PROVIDER=demo
ENV VITE_PREFERENCE_PROVIDER=$VERIFIAI_UI_PREFERENCE_PROVIDER
RUN npm run build

FROM nginxinc/nginx-unprivileged:1.28.2-alpine
COPY nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=build /app/dist /usr/share/nginx/html
EXPOSE 8080
