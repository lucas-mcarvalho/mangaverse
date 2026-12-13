package com.mangaverse.provider.suwayomi;

import com.mangaverse.config.AppProperties;
import com.mangaverse.provider.MockHttp;

/** Cliente do Suwayomi ligado a um servidor simulado (para os testes de integração). */
public final class SuwayomiTestClients {

    private SuwayomiTestClients() {
    }

    public static SuwayomiClient of(MockHttp http) {
        AppProperties.Suwayomi config = new AppProperties.Suwayomi(true, "http://suwayomi.test", null, null, null, 1000, 16);
        return new SuwayomiClient(config, MockHttp.support(), http.client(config.baseUrl()));
    }
}
