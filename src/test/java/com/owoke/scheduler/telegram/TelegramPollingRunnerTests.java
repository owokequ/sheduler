package com.owoke.scheduler.telegram;

import static org.mockito.Mockito.*;

import java.io.IOException;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class TelegramPollingRunnerTests {
    @Test
    void forbiddenRecipientDoesNotBlockFollowingUpdates() throws Exception {
        TelegramApiClient api = mock(TelegramApiClient.class);
        BotStateRepository state = mock(BotStateRepository.class);
        TelegramUpdateHandler handler = mock(TelegramUpdateHandler.class);
        var updates = new JsonMapper().readTree("[{\"update_id\":10},{\"update_id\":11}]");
        when(api.getUpdates(0)).thenReturn(updates);
        doThrow(new TelegramApiException("sendMessage", 403, "Forbidden"))
                .when(handler).handle(updates.get(0));
        new TelegramPollingRunner(api, state, handler).poll();
        verify(state).saveOffset(11);
        verify(handler).handle(updates.get(1));
        verify(state).saveOffset(12);
    }

    @Test
    void transientFailureDoesNotAcknowledgeUpdate() throws Exception {
        TelegramApiClient api = mock(TelegramApiClient.class);
        BotStateRepository state = mock(BotStateRepository.class);
        TelegramUpdateHandler handler = mock(TelegramUpdateHandler.class);
        var updates = new JsonMapper().readTree("[{\"update_id\":10},{\"update_id\":11}]");
        when(api.getUpdates(0)).thenReturn(updates);
        doThrow(new IOException("network unavailable")).when(handler).handle(updates.get(0));
        new TelegramPollingRunner(api, state, handler).poll();
        verify(state, never()).saveOffset(anyLong());
        verify(handler, never()).handle(updates.get(1));
    }
}
