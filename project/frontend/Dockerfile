# 1단계: 정적 파일 빌드
FROM node:24-alpine AS build
WORKDIR /app
COPY package.json package-lock.json ./
RUN npm ci
COPY . .
RUN npm run build

# 2단계: nginx가 화면을 주고 /api는 Spring 컨테이너로 넘긴다 (개발 서버의 프록시와 같은 역할)
FROM nginx:1.27-alpine
COPY nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=build /app/dist /usr/share/nginx/html
