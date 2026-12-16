package ru.ithub.app;

import java.util.List;
import java.util.Map;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
public class ApplicantsController {
    private static final RowMapper<Applicant> MAPPER = (row, index) ->
            new Applicant(row.getInt("id"), row.getString("full_name"), row.getString("phone"));
    private final JdbcTemplate db;

    ApplicantsController(JdbcTemplate db) {
        this.db = db;
    }

    @GetMapping("/health")
    public Map<String, String> health() {
        db.queryForObject("SELECT 1", Integer.class);
        return Map.of("status", "ok", "service", "applicants-service");
    }

    @GetMapping("/applicants")
    public List<Applicant> list() {
        return db.query("SELECT * FROM applicants ORDER BY id", MAPPER);
    }

    @GetMapping("/applicants/{id}")
    public Applicant get(@PathVariable int id) {
        return one(db.query("SELECT * FROM applicants WHERE id=?", MAPPER, id));
    }

    @PostMapping("/applicants")
    @ResponseStatus(HttpStatus.CREATED)
    public Applicant add(@RequestBody ApplicantInput body) {
        validate(body);
        return one(db.query("INSERT INTO applicants(full_name, phone) VALUES (?,?) RETURNING *",
                MAPPER, body.fullName().strip(), body.phone().strip()));
    }

    @PutMapping("/applicants/{id}")
    public Applicant update(@PathVariable int id, @RequestBody ApplicantInput body) {
        validate(body);
        return one(db.query("UPDATE applicants SET full_name=?, phone=? WHERE id=? RETURNING *",
                MAPPER, body.fullName().strip(), body.phone().strip(), id));
    }

    @DeleteMapping("/applicants/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable int id) {
        try {
            if (db.update("DELETE FROM applicants WHERE id=?", id) == 0) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND);
            }
        } catch (DataIntegrityViolationException error) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "У заявителя есть объявления");
        }
    }

    private Applicant one(List<Applicant> rows) {
        return rows.stream().findFirst().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    private void validate(ApplicantInput body) {
        if (!valid(body.fullName(), 200) || !valid(body.phone(), 40)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Укажите ФИО и телефон");
        }
    }

    private boolean valid(String text, int limit) {
        return text != null && !text.isBlank() && text.length() <= limit;
    }

    record Applicant(int id, String fullName, String phone) {}
    record ApplicantInput(String fullName, String phone) {}
}
