FROM node:22-bookworm-slim AS build
WORKDIR /source
COPY employment-front/package*.json ./
RUN npm ci
COPY employment-front/ ./
RUN npm run build

FROM nginx:1.28-alpine
COPY --from=build /source/dist/ /usr/share/nginx/html/
COPY university-student-employment-backend/engineering/containers/nginx.conf /etc/nginx/nginx.conf
COPY university-student-employment-backend/engineering/nginx/campus-site.conf /etc/nginx/snippets/campus-site.conf
