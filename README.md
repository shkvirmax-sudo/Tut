# Aternos-подібний Minecraft-сервер

Власний мінікопі Aternos: сервер у Docker, веб-панель зі Start/Stop, статусом, списком гравців і консоллю, **автовимкнення** після N хвилин без гравців та **публічна IP-адреса** через тунель.

```
docker-compose.yml     minecraft + panel + (playit-тунель)
panel/server.js        веб-панель без залежностей (Node 22)
panel/public/index.html інтерфейс
.env.example           налаштування
```

## Запуск

```bash
cp .env.example .env          # змініть PANEL_PASSWORD і RCON_PASSWORD
docker compose build panel
docker compose create minecraft      # створює сервер, але не запускає
docker compose up -d panel
```

Відкрийте `http://<ваш-хост>:8080`, введіть пароль і натисніть **Запустити**.
Перший запуск довший: завантажується ядро (Paper) і генерується світ.

## Публічна IP-адреса

**Варіант А: тунель playit.gg (без білого IP і проброса портів, як в Aternos)**
1. Зареєструйтесь на https://playit.gg і створіть агента, скопіюйте `SECRET_KEY`.
2. Впишіть його в `.env` як `PLAYIT_SECRET_KEY`.
3. `docker compose --profile tunnel up -d playit`
4. У панелі playit створіть тунель Minecraft Java (локальний порт `25565`).
   Отриману адресу впишіть у `.env` як `PUBLIC_ADDRESS`, потім `docker compose up -d panel`.

**Варіант Б: VPS або білий IP.** Відкрийте порт `25565/tcp` у файрволі, у `PUBLIC_ADDRESS` вкажіть IP або домен. Безкоштовне ім'я виду `name.duckdns.org` можна отримати на duckdns.org.

## Як це працює

- Панель керує контейнером `mc-server` через Docker API (`/var/run/docker.sock`), а команди й список гравців бере через `rcon-cli` всередині контейнера.
- Кожні 30 с панель перевіряє гравців. Якщо їх немає `IDLE_MINUTES` хвилин, сервер зупиняється (`0` вимикає автовимкнення).
- Світ і плагіни лежать у `./data`. Моди й плагіни кладіть у `data/plugins` чи `data/mods`.

## Безпека

- Змініть `PANEL_PASSWORD`. Панель має доступ до Docker, тож це фактично root на хості.
  Не виставляйте порт 8080 в інтернет без HTTPS (reverse proxy на кшталт Caddy) або VPN.
- Порт RCON (25575) назовні не публікується.
- `MC_ONLINE_MODE=FALSE` дозволяє піратські клієнти, але вимикає перевірку акаунтів. Додайте плагін авторизації.
