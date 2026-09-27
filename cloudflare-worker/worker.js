// Бесплатный Worker пересылает запросы бота к Telegram, когда VPS не видит api.telegram.org.
// BOT_TOKEN задаётся только как Secret в Cloudflare; в Git его записывать нельзя.
export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    const token = env.BOT_TOKEN;

    if (!token) {
      return new Response("Worker secret BOT_TOKEN is missing", { status: 503 });
    }

    // Проверка доступности Telegram для GitHub Actions. Данные бота наружу не отдаём.
    if (url.pathname === "/health" && request.method === "GET") {
      try {
        const response = await fetch(`https://api.telegram.org/bot${token}/getMe`);
        const result = await response.json();
        return new Response(result.ok === true ? "OK" : "Telegram rejected bot token", {
          status: result.ok === true ? 200 : 502,
        });
      } catch {
        return new Response("Telegram is unreachable from Worker", { status: 502 });
      }
    }

    // Worker не должен превращаться в открытый прокси для чужих запросов.
    if (request.headers.get("Authorization") !== `Bearer ${token}`) {
      return Response.json({ ok: false, description: "Unauthorized" }, { status: 401 });
    }
    if (!/^\/[A-Za-z][A-Za-z0-9_]*$/.test(url.pathname)
        || !["GET", "POST"].includes(request.method)) {
      return Response.json({ ok: false, description: "Unsupported Bot API request" }, { status: 404 });
    }

    const telegramUrl = new URL(`https://api.telegram.org/bot${token}${url.pathname}${url.search}`);
    const upstreamRequest = new Request(telegramUrl, request);
    upstreamRequest.headers.delete("Authorization");
    return fetch(upstreamRequest);
  },
};
