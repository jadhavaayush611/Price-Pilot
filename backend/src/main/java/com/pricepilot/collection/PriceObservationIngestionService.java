package com.pricepilot.collection;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.sql.Types;
import java.util.Objects;

/**
 * PostgreSQL-native idempotent persistence service for {@code price_observations}.
 * Uses {@code INSERT ... ON CONFLICT DO NOTHING} so conflicts on {@code idempotency_key}
 * or either 6-field partial unique index (seller present / seller null) are safely
 * deduplicated without poisoning the enclosing transaction.
 */
@Service
public class PriceObservationIngestionService {

    private static final String INSERT_ON_CONFLICT_SQL = """
            INSERT INTO price_observations (
                id,
                product_id,
                seller_id,
                provider_id,
                source_identifier,
                raw_price,
                raw_currency,
                canonical_price,
                canonical_currency,
                exchange_rate,
                exchange_rate_source,
                exchange_rate_timestamp,
                observed_at,
                provenance_type,
                verification_status,
                idempotency_key,
                created_at
            ) VALUES (
                ?, ?, ?, ?, ?,
                ?, ?, ?, ?,
                ?, ?, ?,
                ?, ?, ?,
                ?, ?
            )
            ON CONFLICT DO NOTHING
            """;

    private final JdbcTemplate jdbcTemplate;

    public PriceObservationIngestionService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = Objects.requireNonNull(jdbcTemplate, "JdbcTemplate must not be null");
    }

    /**
     * Persists a normalized observation idempotently.
     *
     * @param observation validated observation.
     * @return {@code true} if a new row was inserted, {@code false} if deduplicated by a unique constraint/index.
     */
    @Transactional
    public boolean persistIdempotently(NormalizedPriceObservation observation) {
        if (observation == null) {
            throw new IllegalArgumentException("NormalizedPriceObservation must not be null");
        }

        int rowsAffected = jdbcTemplate.update(
                INSERT_ON_CONFLICT_SQL,
                ps -> {
                    ps.setObject(1, observation.id());
                    ps.setObject(2, observation.productId());
                    if (observation.sellerId() != null) {
                        ps.setObject(3, observation.sellerId());
                    } else {
                        ps.setNull(3, Types.OTHER);
                    }
                    ps.setString(4, observation.providerId());
                    ps.setString(5, observation.sourceIdentifier());
                    ps.setBigDecimal(6, observation.rawPrice());
                    ps.setString(7, observation.rawCurrency());
                    ps.setBigDecimal(8, observation.canonicalPrice());
                    ps.setString(9, observation.canonicalCurrency());
                    ps.setBigDecimal(10, observation.exchangeRate());
                    ps.setString(11, observation.exchangeRateSource());
                    ps.setTimestamp(12, Timestamp.from(observation.exchangeRateTimestamp()));
                    ps.setTimestamp(13, Timestamp.from(observation.observedAt()));
                    ps.setString(14, observation.provenanceType());
                    ps.setString(15, observation.verificationStatus());
                    ps.setString(16, observation.idempotencyKey());
                    ps.setTimestamp(17, Timestamp.from(observation.createdAt()));
                }
        );

        return rowsAffected > 0;
    }
}
