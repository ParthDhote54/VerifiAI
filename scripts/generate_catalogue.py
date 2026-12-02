"""Generate a varied, independent synthetic catalogue and scenario labels."""
import argparse
import json
import random
from datetime import date, timedelta
from pathlib import Path


ROOT = Path(__file__).resolve().parents[1]
SOURCE = "verifiai-synthetic"
TRACKS = {
    "BACKEND": [("Backend Engineering", ["Java", "Spring Boot", "PostgreSQL"], "Design idempotent REST endpoints and improve query plans."),
                ("Server-side Software", ["Kotlin", "Redis", "Docker"], "Own cache invalidation, async workers and service observability."),
                ("API Platform", ["Go", "SQL", "OpenAPI"], "Design request contracts for a multi-team API platform and build integration tests.")],
    "FORWARD_DEPLOYED": [("Forward Deployed Engineering", ["Python", "SQL", "Docker"], "Join customer calls and ship workflow integrations from discovery to rollout."),
                         ("Implementation Engineering", ["Java", "Spring Boot", "REST"], "Build and troubleshoot on-site client integrations and validate their deployment.")],
    "AI_ML": [("Machine Learning Engineering", ["Python", "PyTorch", "NumPy"], "Train retrieval models and evaluate relevance on held-out labels."),
              ("Applied AI", ["Python", "FastAPI", "PostgreSQL"], "Build tool-using agents with structured outputs and measure groundedness."),
              ("NLP Engineering", ["Python", "Transformers", "ONNX"], "Evaluate sentence embeddings and optimize production inference.")],
    "DATA": [("Data Engineering", ["Python", "SQL", "Airflow"], "Create and monitor incremental pipelines for operational event data."),
             ("Analytics Engineering", ["SQL", "dbt", "PostgreSQL"], "Document tested transformation models and investigate data drift.")],
    "DEVOPS": [("Infrastructure Engineering", ["Terraform", "AWS", "Linux"], "Automate deployment and capture operational metrics."),
               ("Site Reliability", ["Go", "Prometheus", "Docker"], "Practice incident triage and improve service health thresholds.")],
    "FRONTEND": [("Frontend Engineering", ["React", "TypeScript", "CSS"], "Build accessible interaction patterns and measure loading performance."),
                 ("Design Systems", ["JavaScript", "Storybook", "CSS"], "Improve component documentation and keyboard navigation.")],
    "QA": [("Quality Engineering", ["Java", "JUnit", "Playwright"], "Run regression checks and build reusable validation fixtures."),
           ("Test Automation", ["Python", "Pytest", "HTTPX"], "Test API error handling and schema compatibility on nightly builds.")],
    "SOFTWARE": [("Software Development", ["Java", "Git", "SQL"], "Implement product features and participate in collaborative code reviews."),
                 ("Developer Tools", ["Rust", "Git", "Linux"], "Improve command-line tooling, documentation and build reproducibility.")],
}
DOMAINS = {"climate": "forecast maintenance for rooftop arrays", "healthtech": "schedule appointments for independent practices",
           "edtech": "route learning feedback for instructors", "logistics": "coordinate warehouse operations",
           "career tech": "help candidates explore engineering work", "developer tools": "shorten test feedback for developers",
           "mobility": "surface information about transit disruptions", "media": "support independent audio producers"}
LOCATIONS = ("Bangalore", "Pune", "Hyderabad", "Chennai", "Mumbai", "Gurgaon", "Delhi")
PREFIXES = ("Aster Quay", "Indigo Birch", "Monsoon Ridge", "Juniper Lantern", "Cedar Atlas", "Violet Foundry",
            "Pebble Meridian", "Kite Grove", "Saffron Trail", "Lotus Relay", "Azure Finch", "Copper Cedar")


def money(amount, period="MONTHLY", kind="STIPEND"):
    return dict(amount=amount, currency="INR", period=period, kind=kind)


def build(as_of: date):
    def stamp(offset):
        return f"{as_of + timedelta(days=offset)}T00:00:00Z"

    def job(key, **facts):
        base = dict(source=SOURCE, sourceId=key, sourceUrl=f"https://jobs.example.invalid/{key}", synthetic=True,
                    title="Backend Engineering Intern", company=f"Synthetic Example {key}",
                    description="Build Java Spring Boot APIs and persistence for candidate preference workflows.",
                    role="BACKEND", employmentType="INTERNSHIP", companyType="PRODUCT", industry="career tech",
                    location="Bangalore", workMode="HYBRID", experienceLevel="ENTRY_LEVEL", minYears=0,
                    maxYears=None, compensation=money(40_000), skills=["Java", "Spring Boot"], postedAt=stamp(-4), expiresAt=stamp(30))
        return base | facts

    anchor = job("S-backend")
    smoke = [anchor,
             job("S-senior", title="Senior Backend Engineering Intern", minYears=5, experienceLevel="SENIOR"),
             job("S-permanent", title="Backend Engineer", employmentType="FULL_TIME"),
             job("S-undisclosed", compensation=None),
             job("S-service-low", companyType="SERVICE", compensation=money(30_000)),
             job("S-service-high", companyType="SERVICE", compensation=money(60_000)),
             job("S-service-unknown", companyType="SERVICE", compensation=None),
             job("S-expired", expiresAt=stamp(-1)),
             job("S-unknown-eligibility", minYears=None),
             job("S-ctc", compensation=money(480_000, "ANNUAL", "CTC")),
             job("S-annual-stipend", compensation=money(480_000, "ANNUAL")),
             job("S-pune", title="Forward Deployed Engineering Intern", role="FORWARD_DEPLOYED", location="Pune"),
             job("S-ai", title="Applied Machine Learning Intern", role="AI_ML", location="Pune", workMode="REMOTE",
                 description="Train and assess sentence representations for information retrieval.", skills=["Python", "PyTorch"]),
             job("S-unknown-company", companyType=None),
             anchor | dict(source="verifiai-synthetic-mirror", sourceId="S-exact-copy", sourceUrl="https://mirror.example.invalid/S-exact-copy"),
             anchor | dict(sourceId="S-potential-copy", sourceUrl="https://jobs.example.invalid/S-potential-copy",
                           description="Implement a separate Java Spring Boot role on the search quality team.")]

    rng = random.Random(37)
    records = smoke.copy()
    roles = list(TRACKS)
    for index in range(240):
        role = roles[index % len(roles)]
        title, skills, work = rng.choice(TRACKS[role])
        employment = rng.choices(("INTERNSHIP", "FULL_TIME", "CONTRACT", "PART_TIME", None), (50, 30, 9, 8, 3))[0]
        level = rng.choices(("ENTRY_LEVEL", "MID_LEVEL", "SENIOR", None), (55, 25, 15, 5))[0]
        min_years = {"ENTRY_LEVEL": 0, "MID_LEVEL": rng.choice((1, 2, 3)), "SENIOR": rng.choice((4, 5, 7)), None: None}[level]
        max_years = rng.choice((None, None, (min_years + 2) if min_years is not None else None))
        company_type = rng.choices(("PRODUCT", "FUNDED_STARTUP", "SERVICE", None), (37, 29, 26, 8))[0]
        industry = rng.choice(list(DOMAINS))
        team = rng.choice(("Research", "Workflow", "Integrations", "Platform", "Customer Engineering", "Developer Experience"))
        company = f"Synthetic {rng.choice(PREFIXES)} {rng.choice(('Labs', 'Studio', 'Works', 'Systems'))}"
        location = rng.choice((*LOCATIONS, None))
        mode = rng.choices(("REMOTE", "HYBRID", "ONSITE", None), (25, 35, 35, 5))[0]
        if rng.random() < .18:
            compensation = None
        elif employment == "INTERNSHIP":
            compensation = money(rng.choice((14_000, 20_000, 25_000, 33_000, 45_000, 55_000, 72_000)))
        else:
            compensation = money(rng.choice((420_000, 560_000, 800_000, 1_200_000, 1_950_000)), "ANNUAL", rng.choice(("CTC", "BASE_SALARY")))
        posted = -rng.randint(2, 100)
        expiry = rng.choice((None, stamp(-1), stamp(rng.randint(7, 70))))
        suffix = {"INTERNSHIP": "Intern", "FULL_TIME": "Engineer", "CONTRACT": "Contractor", "PART_TIME": "Associate", None: "Opening"}[employment]
        description = f"{work} The {team} team builds tools to {DOMAINS[industry]}. Work includes {rng.choice(('pairing with engineers', 'writing operational runbooks', 'reviewing customer requirements', 'testing rollout quality', 'documenting design decisions'))}."
        records.append(job(f"J-{index + 1:03}", title=f"{title} {suffix} · {team}", company=company,
                           role=role, employmentType=employment, experienceLevel=level, minYears=min_years, maxYears=max_years,
                           companyType=company_type, industry=industry, location=location, workMode=mode,
                           description=description if rng.random() > .04 else None, skills=skills if rng.random() > .07 else None,
                           compensation=compensation, postedAt=stamp(posted), expiresAt=expiry))

    def classify(record, persona):
        pay = record["compensation"]
        stipend = pay["amount"] / (12 if pay["period"] == "ANNUAL" else 1) if pay and pay["kind"] == "STIPEND" else None
        rejected = (record["expiresAt"] is not None and record["expiresAt"] <= stamp(0)
                    or record["employmentType"] not in (None, "INTERNSHIP")
                    or record["experienceLevel"] not in (None, "ENTRY_LEVEL") or (record["minYears"] or 0) > 0)
        unknown = any(record[name] is None for name in ("employmentType", "experienceLevel", "minYears"))
        if persona == "java-backend":
            minimum = 50_000 if record["companyType"] == "SERVICE" else 25_000
            rejected |= stipend is not None and stipend < minimum
            unknown |= stipend is None or record["companyType"] is None
            relevant = record["role"] in ("BACKEND", "FORWARD_DEPLOYED") and bool({"Java", "Spring Boot"} & set(record["skills"] or []))
        else:
            relevant = record["role"] in ("AI_ML", "DATA") and "Python" in (record["skills"] or [])
        return dict(relevant=bool(relevant and not rejected and not unknown), violation=bool(rejected), uncertain=bool(unknown and not rejected))

    labels = {persona: {record["sourceId"]: classify(record, persona) for record in records if record["sourceId"] != "S-exact-copy"}
              for persona in ("java-backend", "python-ai")}
    duplicates = {record["sourceId"]: "DISTINCT" for record in records}
    duplicates.update({"S-exact-copy": "CONFIRMED_DUPLICATE", "S-potential-copy": "POTENTIAL_DUPLICATE"})
    return records, {"asOf": as_of.isoformat(), "personas": labels, "duplicates": duplicates}


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--as-of", type=date.fromisoformat, default=date.today())
    args = parser.parse_args()
    records, labels = build(args.as_of)
    for file, value in (("jobs.json", records), ("smoke-labels.json", labels)):
        (ROOT / "datasets" / file).write_text(json.dumps(value, ensure_ascii=False, indent=2) + "\n", encoding="utf-8", newline="\n")
    print(f"Generated {len(records)} synthetic listings and two sets of labels")
