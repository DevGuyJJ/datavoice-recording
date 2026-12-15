package com.datavoice.location;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

@Repository
public class LocationRepository {

    // ST_X = longitude, ST_Y = latitude. geography -> geometry cast only for reading the coordinates.
    private static final RowMapper<PointView> POINT = (rs, i) -> new PointView(
            rs.getTimestamp("recorded_at").toInstant(), rs.getDouble("lat"), rs.getDouble("lon"));

    private static final String SELECT =
            "SELECT recorded_at, ST_Y(geom::geometry) AS lat, ST_X(geom::geometry) AS lon FROM location_ping ";

    private final JdbcTemplate jdbc;

    public LocationRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** @return false if a ping for this device and timestamp already existed (idempotent re-send). */
    public boolean insert(String deviceId, Instant timestamp, double lat, double lon) {
        return jdbc.update("INSERT INTO location_ping(device_id, recorded_at, geom) "
                        + "VALUES (?, ?, ST_SetSRID(ST_MakePoint(?, ?), 4326)::geography) "   // MakePoint(lon, lat)
                        + "ON CONFLICT (device_id, recorded_at) DO NOTHING",
                deviceId, Timestamp.from(timestamp), lon, lat) == 1;
    }

    public Optional<PointView> last(String deviceId) {
        return jdbc.query(SELECT + "WHERE device_id = ? ORDER BY recorded_at DESC LIMIT 1", POINT, deviceId)
                .stream().findFirst();
    }

    public List<PointView> range(String deviceId, Instant from, Instant to, int limit) {
        return jdbc.query(SELECT + "WHERE device_id = ? AND recorded_at >= ? AND recorded_at <= ? "
                        + "ORDER BY recorded_at ASC LIMIT ?",
                POINT, deviceId, Timestamp.from(from), Timestamp.from(to), limit);
    }
}
