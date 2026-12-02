package com.verifiai.candidate;

import com.verifiai.common.Text;
import com.verifiai.preference.Preferences.Rule;
import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Entity
@Table(name = "candidate")
public class Candidate {
    @Id private UUID id;
    private String owner;
    private String name;
    private String headline;
    private String education;
    private String background;
    private BigDecimal experienceYears;
    private String region;
    @JdbcTypeCode(SqlTypes.JSON) private List<String> workAuthorizations;
    @JdbcTypeCode(SqlTypes.JSON) private List<String> skills;
    @JdbcTypeCode(SqlTypes.JSON) private List<Rule> rules;
    private long preferenceVersion;
    @Version private Long rowVersion;
    private Instant createdAt;
    private Instant updatedAt;

    protected Candidate() { }

    public Candidate(String owner, String name, BigDecimal experienceYears, List<String> skills) {
        this(owner, name, experienceYears, skills, null, null);
    }

    public Candidate(String owner, String name, BigDecimal experienceYears, List<String> skills,
                     String region, List<String> workAuthorizations) {
        id = UUID.randomUUID();
        this.owner = owner;
        rules = List.of();
        createdAt = Instant.now();
        reviseProfile(name, experienceYears, skills, region, workAuthorizations);
    }

    public void reviseProfile(String name, BigDecimal experienceYears, List<String> skills) {
        reviseProfile(name, experienceYears, skills, region, workAuthorizations);
    }

    public void reviseProfile(String name, BigDecimal experienceYears, List<String> skills,
                              String region, List<String> workAuthorizations) {
        this.name = name.strip();
        this.experienceYears = experienceYears;
        this.region = Text.region(region);
        this.workAuthorizations = Text.regions(workAuthorizations);
        this.skills = Text.skills(skills);
        updatedAt = Instant.now();
    }

    public void revisePreferences(List<Rule> next) {
        rules = List.copyOf(next);
        preferenceVersion++;
        updatedAt = Instant.now();
    }

    public UUID id() { return id; }

    void describe(String headline, String education, String background) {
        this.headline = blankToNull(headline);
        this.education = blankToNull(education);
        this.background = blankToNull(background);
    }

    private static String blankToNull(String value) { return value == null || value.isBlank() ? null : value.strip(); }
    public BigDecimal experienceYears() { return experienceYears; }
    public String region() { return region; }
    public List<String> workAuthorizations() { return workAuthorizations; }
    public List<String> skills() { return skills; }
    public List<Rule> rules() { return rules; }
    public long preferenceVersion() { return preferenceVersion; }
    public Long rowVersion() { return rowVersion; }

    public CandidateApi.Profile profile() {
        return new CandidateApi.Profile(id, name, experienceYears, skills, rowVersion, createdAt, updatedAt, region, workAuthorizations,
                headline, education, background);
    }
}
