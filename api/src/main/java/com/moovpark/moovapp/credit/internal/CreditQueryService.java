package com.moovpark.moovapp.credit.internal;

import com.moovpark.moovapp.credit.CreditQuery;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

@Service
class CreditQueryService implements CreditQuery {

    private final JdbcClient jdbc;

    CreditQueryService(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Map<UUID, Integer> balances(Collection<UUID> centerIds) {
        Map<UUID, Integer> balances = new HashMap<>();
        if (centerIds.isEmpty()) {
            return balances;
        }
        jdbc.sql("SELECT id, credit_balance FROM centers WHERE id IN (:ids)")
                .param("ids", centerIds)
                .query((rs, row) -> {
                    balances.put(rs.getObject("id", UUID.class), rs.getInt("credit_balance"));
                    return null;
                })
                .list();
        return balances;
    }
}
