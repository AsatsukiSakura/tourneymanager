package com.tourneymanager.osu;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tourneymanager.support.OsuStubServer;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;

class MetadataCacheTest {
    @Test
    void cacheIsBoundedAndDropsExpiredKeysWithoutReloadingThem() {
        try (var stub = new OsuStubServer()) {
            OsuProperties props = new OsuProperties();
            props.setClientId("123");
            props.setClientSecret("test");
            props.setRedirectUri(stub.baseUrl() + "/callback");
            props.setTokenUrl(stub.baseUrl() + "/oauth/token");
            props.setApiBaseUrl(stub.baseUrl());
            props.setMinIntervalMs(0);
            props.setCacheTtl(Duration.ofSeconds(10));
            stub.setDefault("/oauth/token", OsuStubServer.StubResponse.json(200, "{\"access_token\":\"t\"}"));
            AtomicLong time = new AtomicLong();
            OsuApiClient client = new OsuApiClient(props, new ObjectMapper(), time::get, 1024);
            for (int i = 1; i <= 12; i++) {
                stub.setDefault("/beatmaps/" + i, OsuStubServer.StubResponse.json(200,
                        "{\"id\":" + i + ",\"version\":\"V\",\"beatmapset\":{\"artist\":\"A\",\"title\":\"T\"}}"));
                client.getBeatmap(i);
                if (i == 1) client.getBeatmap(i);
            }
            assertThat(stub.hits("/beatmaps/1")).isOne();
            var stats = client.metadataCacheStats();
            assertThat(stats.hitRate()).isPositive();
            assertThat(stats.weight()).isBetween(1L, 1024L);
            assertThat(stats.evictions()).isPositive();
            time.addAndGet(Duration.ofSeconds(11).toNanos());
            assertThat(client.metadataCacheStats().entries()).isZero();
        }
    }
}
