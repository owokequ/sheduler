package com.owoke.scheduler.telegram;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Component;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Component
public class TelegramApiClient {
    private final HttpClient httpClient = HttpClient.newHttpClient();
    private final TelegramProperties properties;
    private final JsonMapper jsonMapper;
    private volatile String botUsername;

    public TelegramApiClient(TelegramProperties properties, JsonMapper jsonMapper) {
        this.properties = properties;
        this.jsonMapper = jsonMapper;
    }

    /** Читаем события через long polling: Telegram может держать запрос до 20 секунд. */
    public JsonNode getUpdates(long offset) throws Exception {
        String query = "?timeout=20&allowed_updates=%5B%22message%22%2C%22callback_query%22%5D"
                + "&offset=" + offset;

        HttpRequest request = requestBuilder("getUpdates", query)
                .timeout(Duration.ofSeconds(30))
                .GET()
                .build();

        HttpResponse<String> response = httpClient.send(
                request, HttpResponse.BodyHandlers.ofString());

        return parseResponse("getUpdates", response).path("result");
    }

    /** Имя для deep link получаем у Bot API, без отдельной настройки окружения. */
    public String botUsername() throws Exception {
        String known = botUsername;
        if (known != null) {
            return known;
        }
        HttpRequest request = requestBuilder("getMe", "")
                .timeout(Duration.ofSeconds(10)).GET().build();
        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        String username = parseResponse("getMe", response).path("result").path("username").asString();
        if (username.isBlank()) {
            throw new IllegalStateException("У бота нет username для ссылки приглашения");
        }
        botUsername = username;
        return username;
    }

    public long sendMessage(long chatId, String text) throws Exception {
        return sendMessage(chatId, text, null);
    }

    public long sendMessage(long chatId, String text, Map<String, Object> replyMarkup) throws Exception {
        String form = "chat_id=" + chatId
                + "&text=" + URLEncoder.encode(TelegramText.limit(text), StandardCharsets.UTF_8);
        if (replyMarkup != null) {
            form += "&reply_markup=" + URLEncoder.encode(
                    jsonMapper.writeValueAsString(replyMarkup), StandardCharsets.UTF_8);
        }
        return post("sendMessage", form).path("result").path("message_id").asLong();
    }

    public void editMessageText(long chatId, long messageId, String text,
            Map<String, Object> inlineKeyboard) throws Exception {
        String form = "chat_id=" + chatId + "&message_id=" + messageId
                + "&text=" + URLEncoder.encode(TelegramText.limit(text), StandardCharsets.UTF_8)
                + "&reply_markup=" + URLEncoder.encode(
                        jsonMapper.writeValueAsString(inlineKeyboard), StandardCharsets.UTF_8);
        try {
            post("editMessageText", form);
        } catch (IllegalStateException e) {
            // Повторное нажатие на ту же кнопку может ничего не изменить — это не ошибка UI.
            if (!e.getMessage().contains("message is not modified")) {
                throw e;
            }
        }
    }

    public void clearInlineKeyboard(long chatId, long messageId) throws Exception {
        post("editMessageReplyMarkup", "chat_id=" + chatId + "&message_id=" + messageId);
    }

    public void answerCallbackQuery(String callbackId) throws Exception {
        String form = "callback_query_id=" + URLEncoder.encode(callbackId, StandardCharsets.UTF_8);
        post("answerCallbackQuery", form);
    }

    /** Публикуем команды для системной кнопки Menu в личном чате. */
    public void setMyCommands(List<Map<String, String>> commands) throws Exception {
        String form = "commands=" + URLEncoder.encode(
                jsonMapper.writeValueAsString(commands), StandardCharsets.UTF_8)
                + "&scope=" + URLEncoder.encode("{\"type\":\"all_private_chats\"}",
                        StandardCharsets.UTF_8);
        post("setMyCommands", form);
    }

    public void setCommandsMenuButton() throws Exception {
        String menu = jsonMapper.writeValueAsString(Map.of("type", "commands"));
        post("setChatMenuButton", "menu_button="
                + URLEncoder.encode(menu, StandardCharsets.UTF_8));
    }

    private JsonNode post(String method, String form) throws Exception {
        HttpRequest request = requestBuilder(method, "")
                .timeout(Duration.ofSeconds(10))
                .header("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
                .POST(HttpRequest.BodyPublishers.ofString(form, StandardCharsets.UTF_8))
                .build();

        HttpResponse<String> response = httpClient.send(
                request, HttpResponse.BodyHandlers.ofString());

        return parseResponse(method, response);
    }

    /** При использовании Worker токен передаётся в заголовке, а не в URL запроса к нему. */
    private HttpRequest.Builder requestBuilder(String method, String query) {
        String baseUrl = properties.useProxy()
                ? properties.proxyUrl()
                : "https://api.telegram.org/bot" + properties.token();
        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(URI.create(baseUrl + "/" + method + query));
        if (properties.useProxy()) {
            builder.header("Authorization", "Bearer " + properties.token());
        }
        return builder;
    }

    private JsonNode parseResponse(String method, HttpResponse<String> response) throws Exception {
        JsonNode body = jsonMapper.readTree(response.body());
        if (response.statusCode() != 200) {
            throw new TelegramApiException(method, response.statusCode(),
                    body.path("description").asString());
        }
        if (!body.path("ok").asBoolean()) {
            throw new TelegramApiException(method, body.path("error_code").asInt(),
                    body.path("description").asString());
        }
        return body;
    }
}
