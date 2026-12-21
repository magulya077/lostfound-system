package ru.ithub.app;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

@RestController
public class LostItemController {

    private static final Logger log = LoggerFactory.getLogger(LostItemController.class);
    private static final String CACHE_KEY = "lost-items:all";

    private static final RowMapper<LostItem> ROW = (rs, n) -> new LostItem(
        rs.getLong("id"), rs.getLong("applicant_id"),
        rs.getString("item"), rs.getString("place"), rs.getInt("days_ago"),
        rs.getBoolean("found"));

    private final JdbcTemplate db;
    private final StringRedisTemplate redis;
    private final ObjectMapper json;
    private final RestClient people;
    private final RestClient notify;

    public LostItemController(JdbcTemplate db, StringRedisTemplate redis, ObjectMapper json,
                              @Value("${app.people-url}") String peopleUrl,
                              @Value("${app.notify-url}") String notifyUrl) {
        this.db = db;
        this.redis = redis;
        this.json = json;
        this.people = RestClient.create(peopleUrl);
        this.notify = RestClient.create(notifyUrl);
    }

    @GetMapping("/health")
    public Map<String, String> health() {
        return Map.of("status", "ok", "service", "lost-items-service");
    }

    @GetMapping("/lost-items")
    public ResponseEntity<List<LostItem>> all() throws Exception {
        String cached = redis.opsForValue().get(CACHE_KEY);
        if (cached != null) {
            List<LostItem> list = json.readValue(cached, new TypeReference<List<LostItem>>() {});
            return ResponseEntity.ok().header("X-Cache", "HIT").body(list);
        }
        List<LostItem> list = db.query("SELECT * FROM lost_items ORDER BY id", ROW);
        redis.opsForValue().set(CACHE_KEY, json.writeValueAsString(list),
            Duration.ofSeconds(30));
        return ResponseEntity.ok().header("X-Cache", "MISS").body(list);
    }

    @GetMapping("/lost-items/{id}")
    public ResponseEntity<LostItem> one(@PathVariable("id") long id) {
        List<LostItem> found = db.query("SELECT * FROM lost_items WHERE id = ?", ROW, id);
        if (found.isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok(found.get(0));
    }

    @PostMapping("/lost-items")
    public ResponseEntity<?> create(@RequestBody LostItemInput in) {
        if (in.item() == null || in.item().isBlank()) {
            return ResponseEntity.badRequest().body(Map.of("error", "item обязателен"));
        }
        try {
            people.get().uri("/applicants/{id}", in.applicantId()).retrieve().toBodilessEntity();
        } catch (HttpClientErrorException.NotFound e) {
            return ResponseEntity.badRequest().body(Map.of("error", "заявитель не найден: "
                + in.applicantId()));
        } catch (RestClientException e) {
            log.error("Сервис applicants-service недоступен: {}", e.getMessage());
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(Map.of("error", "applicants-service недоступен"));
        }
        Long id = db.queryForObject(
            "INSERT INTO lost_items (applicant_id, item, place, days_ago, found) VALUES (?, ?, ?, ?, ?) RETURNING id",
            Long.class, in.applicantId(), in.item(), in.place(), in.daysAgo(), in.found());
        redis.delete(CACHE_KEY);
        sendNotification("Новая запись - потерянная вещь #" + id + ": " + in.item() +
            " (заявитель id=" + in.applicantId() + ")");
        log.info("Сохранено: потерянная вещь, id={}", id);
        return ResponseEntity.status(HttpStatus.CREATED).body(new LostItem(id,
            in.applicantId(), in.item(), in.place(), in.daysAgo(), in.found()));
    }

    @PutMapping("/lost-items/{id}")
    public ResponseEntity<?> update(@PathVariable("id") long id, @RequestBody LostItemInput in) {
        int rows = db.update("UPDATE lost_items SET applicant_id = ?, item = ?, place = ?, days_ago = ?, found = ? WHERE id = ?",
            in.applicantId(), in.item(), in.place(), in.daysAgo(), in.found(), id);
        if (rows == 0) {
            return ResponseEntity.notFound().build();
        }
        redis.delete(CACHE_KEY);
        return ResponseEntity.ok(new LostItem(id, in.applicantId(), in.item(), in.place(),
            in.daysAgo(), in.found()));
    }

    @DeleteMapping("/lost-items/{id}")
    public ResponseEntity<Void> delete(@PathVariable("id") long id) {
        int rows = db.update("DELETE FROM lost_items WHERE id = ?", id);
        if (rows == 0) {
            return ResponseEntity.notFound().build();
        }
        redis.delete(CACHE_KEY);
        sendNotification("Удалено: потерянная вещь #" + id);
        return ResponseEntity.noContent().build();
    }

    private void sendNotification(String text) {
        try {
            notify.post().uri("/notify")
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("message", text))
                .retrieve()
                .toBodilessEntity();
        } catch (RestClientException e) {
            log.warn("Уведомление не отправлено: {}", e.getMessage());
        }
    }
}
