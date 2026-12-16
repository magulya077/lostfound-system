package ru.ithub.app;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.server.ResponseStatusException;

@RestController
public class LostItemsController {
    private static final Logger LOG = LoggerFactory.getLogger(LostItemsController.class);
    private static final String VERSION = "lost-items:version";
    private static final RowMapper<LostItem> MAPPER = (row, index) -> new LostItem(
            row.getInt("id"), row.getInt("applicant_id"), row.getString("item"),
            row.getString("place"), row.getInt("days_ago"), row.getBoolean("found"));
    private final JdbcTemplate db;
    private final ObjectMapper json;
    private final RedisCache cache;
    private final RestClient applicants;
    private final RestClient notifications;

    LostItemsController(JdbcTemplate db, ObjectMapper json, RedisCache cache,
            @Value("${APPLICANTS_URL}") String applicantsUrl, @Value("${NOTIFY_URL}") String notifyUrl) {
        this.db = db;
        this.json = json;
        this.cache = cache;
        var http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
        var factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(Duration.ofSeconds(2));
        applicants = RestClient.builder().baseUrl(applicantsUrl).requestFactory(factory).build();
        notifications = RestClient.builder().baseUrl(notifyUrl).requestFactory(factory).build();
    }

    @GetMapping("/health")
    public Map<String, String> health() {
        db.queryForObject("SELECT 1", Integer.class);
        return Map.of("status", "ok", "service", "lost-items-service");
    }

    @GetMapping(value = "/lost-items", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<String> all() throws JsonProcessingException {
        String version = cache.command("GET", VERSION).orElse("0");
        String key = "lost-items:list:" + version;
        var existing = cache.command("GET", key);
        if (existing.isPresent()) {
            return ResponseEntity.ok().header("X-Cache", "HIT").body(existing.get());
        }
        String body = json.writeValueAsString(db.query("SELECT * FROM lost_items ORDER BY id", MAPPER));
        cache.command("SETEX", key, "20", body);
        return ResponseEntity.ok().header("X-Cache", "MISS").body(body);
    }

    @GetMapping("/lost-items/{id}")
    public LostItem get(@PathVariable int id) {
        return one(db.query("SELECT * FROM lost_items WHERE id=?", MAPPER, id));
    }

    @PostMapping("/lost-items")
    @ResponseStatus(HttpStatus.CREATED)
    public LostItem add(@RequestBody ItemInput body) {
        validate(body);
        LostItem item;
        try {
            item = one(db.query("""
                    INSERT INTO lost_items(applicant_id, item, place, days_ago, found)
                    VALUES (?,?,?,?,?) RETURNING *
                    """, MAPPER, body.applicantId(), body.item().strip(), body.place().strip(),
                    body.daysAgo(), Boolean.TRUE.equals(body.found())));
        } catch (DataIntegrityViolationException error) {
            throw missingApplicant(body.applicantId());
        }
        cache.command("INCR", VERSION);
        try {
            notifications.post().uri("/notify").body(Map.of("message",
                    "Новая запись о потере #" + item.id() + " (заявитель id=" + item.applicantId() + ")"))
                    .retrieve().toBodilessEntity();
        } catch (RestClientException error) {
            LOG.warn("Уведомление о записи {} не доставлено", item.id(), error);
        }
        return item;
    }

    @PutMapping("/lost-items/{id}")
    public LostItem update(@PathVariable int id, @RequestBody ItemInput body) {
        validate(body);
        try {
            LostItem updated = one(db.query("""
                    UPDATE lost_items SET applicant_id=?, item=?, place=?, days_ago=?, found=?
                    WHERE id=? RETURNING *
                    """, MAPPER, body.applicantId(), body.item().strip(), body.place().strip(),
                    body.daysAgo(), Boolean.TRUE.equals(body.found()), id));
            cache.command("INCR", VERSION);
            return updated;
        } catch (DataIntegrityViolationException error) {
            throw missingApplicant(body.applicantId());
        }
    }

    @DeleteMapping("/lost-items/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable int id) {
        if (db.update("DELETE FROM lost_items WHERE id=?", id) == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        cache.command("INCR", VERSION);
    }

    private ResponseStatusException missingApplicant(Integer id) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, "Заявитель не найден: " + id);
    }

    private LostItem one(List<LostItem> rows) {
        return rows.stream().findFirst().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    private void validate(ItemInput body) {
        if (body.applicantId() == null || body.applicantId() < 1 || body.daysAgo() == null
                || body.daysAgo() < 0 || !valid(body.item()) || !valid(body.place())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Укажите заявителя, вещь, место и давность");
        }
        try {
            applicants.get().uri("/applicants/{id}", body.applicantId()).retrieve().toBodilessEntity();
        } catch (HttpClientErrorException.NotFound error) {
            throw missingApplicant(body.applicantId());
        } catch (RestClientException error) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Сервис заявителей недоступен");
        }
    }

    private boolean valid(String text) {
        return text != null && !text.isBlank() && text.length() <= 200;
    }

    record LostItem(int id, int applicantId, String item, String place, int daysAgo, boolean found) {}
    record ItemInput(Integer applicantId, String item, String place, Integer daysAgo, Boolean found) {}
}
