package com.tourneymanager;

import com.tourneymanager.support.ApiTestBase;
import org.apache.ibatis.executor.statement.StatementHandler;
import org.apache.ibatis.plugin.Interceptor;
import org.apache.ibatis.plugin.Intercepts;
import org.apache.ibatis.plugin.Invocation;
import org.apache.ibatis.plugin.Signature;
import org.apache.ibatis.session.SqlSession;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;

import java.sql.Connection;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Import(TournamentQueryCountTest.Counter.class)
class TournamentQueryCountTest extends ApiTestBase {
    @Intercepts(@Signature(type = StatementHandler.class, method = "prepare", args = {Connection.class, Integer.class}))
    static class Counter implements Interceptor {
        final AtomicInteger prepared = new AtomicInteger();

        @Override
        public Object intercept(Invocation invocation) throws Throwable {
            prepared.incrementAndGet();
            return invocation.proceed();
        }
    }

    @Autowired Counter counter;
    @Autowired SqlSession session;

    @Test
    void pageSizeDoesNotChangeSqlCount() throws Exception {
        String host = login(19700);
        for (int i = 0; i < 50; i++) {
            long id = createTournament(host, null);
            setStatus(id, host, "REGISTRATION");
        }
        for (int size : List.of(1, 10, 50)) {
            session.clearCache();
            counter.prepared.set(0);
            get("/api/tournaments?size=" + size, null).andExpect(status().isOk())
                    .andExpect(jsonPath("$.items.length()").value(size))
                    .andExpect(jsonPath("$.items[0].entrantCount").value(0))
                    .andExpect(jsonPath("$.items[0].registrationCount").value(0))
                    .andExpect(jsonPath("$.items[0].approvedTeamCount").value(0));
            assertThat(counter.prepared.get()).isEqualTo(3);
        }
    }
}
