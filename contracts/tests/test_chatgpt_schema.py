"""Contract checks using synthetic records only; no backend implementation."""

import copy
import json
from pathlib import Path
import unittest

from jsonschema import Draft202012Validator, FormatChecker


CONTRACTS = Path(__file__).resolve().parents[1]
SCHEMA = json.loads((CONTRACTS / "tallyjob-chatgpt-schema-v1.json").read_text(encoding="utf-8"))
TEMPLATE = json.loads((CONTRACTS / "tallyjob-template-v1.json").read_text(encoding="utf-8"))


def synthetic_record(status="ANALYZED", simulated=False):
    record = copy.deepcopy(TEMPLATE)
    record["job"].update(
        company="Empresa Sintetica",
        title="Vaga ficticia para validacao",
        source="LINKEDIN",
        applicationPlatform="COMPANY_WEBSITE",
        externalId="synthetic-job-001",
        jobUrl="https://example.invalid/jobs/synthetic-job-001",
        postedAt="2026-01-02",
    )
    record["analysis"]["recommendedResumeId"] = "01"
    record["analysis"]["skills"] = [{
        "name": "Competencia sintetica",
        "requirementType": "REQUIRED",
        "status": "PARTIAL",
        "requirementGroup": None,
        "evidence": "Evidencia ficticia para teste.",
    }]
    record["analysis"]["risks"] = [{"description": "Pendencia sintetica.", "severity": "LOW"}]
    record["analysis"]["resumeImprovementSuggestions"] = [{
        "section": "Secao sintetica",
        "currentText": None,
        "suggestedText": None,
        "reason": None,
        "requiresConfirmation": True,
    }]
    record["application"].update(status=status, simulated=simulated)
    if status == "APPLIED":
        # The used resume need not equal the recommended one.
        record["application"].update(usedResumeId="02", confirmedByUser=True)
    return record


class ChatGPTSchemaTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        checker = FormatChecker()
        missing_formats = {"date", "uri"} - checker.checkers.keys()
        if missing_formats:
            raise RuntimeError(f"Install jsonschema[format-nongpl]; missing formats: {missing_formats}")
        cls.validator = Draft202012Validator(SCHEMA, format_checker=checker)

    def assertValid(self, record):
        errors = list(self.validator.iter_errors(record))
        self.assertEqual([], [f"{list(e.path)}: {e.message}" for e in errors])

    def assertInvalid(self, record):
        self.assertTrue(list(self.validator.iter_errors(record)), "Invalid record was accepted")

    def test_schema_matches_draft_metaschema(self):
        self.assertEqual("https://json-schema.org/draft/2020-12/schema", SCHEMA["$schema"])
        Draft202012Validator.check_schema(SCHEMA)

    def test_original_template_is_valid(self):
        self.assertValid(TEMPLATE)

    def test_all_statuses_real_and_simulated(self):
        for status in ("ANALYZED", "APPLIED", "SKIPPED"):
            for simulated in (False, True):
                with self.subTest(status=status, simulated=simulated):
                    self.assertValid(synthetic_record(status, simulated))

    def test_applied_date_can_be_known_or_unknown(self):
        for date in (None, "2024-02-29"):
            record = synthetic_record("APPLIED")
            record["application"]["appliedAt"] = date
            self.assertValid(record)

    def test_applied_requires_confirmation_and_used_resume(self):
        for simulated in (False, True):
            for field, values in (("confirmedByUser", (False, None)), ("usedResumeId", (None, "03"))):
                for value in values:
                    with self.subTest(simulated=simulated, field=field, value=value):
                        record = synthetic_record("APPLIED", simulated)
                        record["application"][field] = value
                        self.assertInvalid(record)

    def test_unsent_statuses_reject_application_data(self):
        for status in ("ANALYZED", "SKIPPED"):
            for simulated in (False, True):
                for field, value in (("confirmedByUser", True), ("usedResumeId", "01"), ("appliedAt", "2026-01-02")):
                    with self.subTest(status=status, simulated=simulated, field=field):
                        record = synthetic_record(status, simulated)
                        record["application"][field] = value
                        self.assertInvalid(record)

    def test_total_score_boundaries(self):
        for value in (None, 0, 50, 100):
            record = synthetic_record()
            record["analysis"]["resumeScores"][0]["score"] = value
            self.assertValid(record)
        for value in (-1, 101, 50.5, "75", True):
            with self.subTest(value=value):
                record = synthetic_record()
                record["analysis"]["resumeScores"][0]["score"] = value
                self.assertInvalid(record)

    def test_breakdown_accepts_redistributed_weights_and_null(self):
        record = synthetic_record()
        record["analysis"]["resumeScores"][0].update(score=100, scoreBreakdown={
            "requiredQualifications": 100,
            "experienceEducationSeniority": None,
            "preferredQualifications": None,
        })
        self.assertValid(record)
        record["analysis"]["resumeScores"][0]["scoreBreakdown"]["requiredQualifications"] = 82.35
        self.assertValid(record)
        for value in (-0.01, 100.01, "60", False):
            with self.subTest(value=value):
                record["analysis"]["resumeScores"][0]["scoreBreakdown"]["requiredQualifications"] = value
                self.assertInvalid(record)

    def test_curriculum_pairs_and_cardinality(self):
        record = synthetic_record()
        record["analysis"]["resumeScores"].reverse()
        self.assertValid(record)
        for alteration in ("duplicate", "missing", "extra", "wrong_type"):
            with self.subTest(alteration=alteration):
                record = synthetic_record()
                scores = record["analysis"]["resumeScores"]
                if alteration == "duplicate":
                    scores[1] = copy.deepcopy(scores[0])
                elif alteration == "missing":
                    scores.pop()
                elif alteration == "extra":
                    scores.append(copy.deepcopy(scores[0]))
                else:
                    scores[0]["resumeType"] = "ARTIFICIAL_INTELLIGENCE"
                self.assertInvalid(record)

    def test_skill_enums(self):
        for requirement in ("REQUIRED", "PREFERRED", "RELATED"):
            for status in ("MATCHED", "PARTIAL", "NOT_DEMONSTRATED"):
                record = synthetic_record()
                record["analysis"]["skills"][0].update(requirementType=requirement, status=status)
                self.assertValid(record)
        for field, value in (("requirementType", "OPTIONAL"), ("status", "NOT_APPLICABLE"), ("evidence", 7)):
            record = synthetic_record()
            record["analysis"]["skills"][0][field] = value
            self.assertInvalid(record)

    def test_risks_and_suggestions(self):
        for severity in ("HIGH", "MEDIUM", "LOW"):
            record = synthetic_record()
            record["analysis"]["risks"][0]["severity"] = severity
            self.assertValid(record)
        record = synthetic_record()
        record["analysis"]["risks"][0]["severity"] = "CRITICAL"
        self.assertInvalid(record)
        record = synthetic_record()
        record["analysis"]["resumeImprovementSuggestions"][0]["requiresConfirmation"] = "true"
        self.assertInvalid(record)

    def test_required_keys_at_every_object(self):
        def visit(value, path=()):
            if isinstance(value, dict):
                for key, child in value.items():
                    with self.subTest(path=path + (key,)):
                        record = synthetic_record()
                        target = record
                        for component in path:
                            target = target[component]
                        del target[key]
                        self.assertInvalid(record)
                    visit(child, path + (key,))
            elif isinstance(value, list):
                for index, child in enumerate(value):
                    visit(child, path + (index,))
        visit(synthetic_record())

    def test_unknown_properties_are_rejected(self):
        for path in ((), ("metadata",), ("job",), ("analysis",), ("application",),
                     ("analysis", "resumeScores", 0), ("analysis", "resumeScores", 0, "scoreBreakdown"),
                     ("analysis", "skills", 0), ("analysis", "risks", 0),
                     ("analysis", "resumeImprovementSuggestions", 0)):
            with self.subTest(path=path):
                record = synthetic_record()
                target = record
                for component in path:
                    target = target[component]
                target["inventedField"] = None
                self.assertInvalid(record)

    def test_dates_and_uris_require_format_checking(self):
        for path, value in ((("job", "postedAt"), "2026-02-30"),
                            (("application", "appliedAt"), "2026-01-02T10:00:00Z"),
                            (("job", "jobUrl"), "not a URI")):
            with self.subTest(path=path, value=value):
                record = synthetic_record("APPLIED")
                record[path[0]][path[1]] = value
                self.assertInvalid(record)

    def test_version_enums_and_boolean_types(self):
        for path, value in ((("metadata", "schemaVersion"), "2.0"),
                            (("metadata", "aiProvider"), "MUSE"),
                            (("job", "source"), "UNLISTED"),
                            (("job", "workModel"), "MIXED"),
                            (("job", "seniority"), "EXPERT"),
                            (("analysis", "applicationPriority"), "URGENT"),
                            (("analysis", "recommendApplication"), "false"),
                            (("application", "simulated"), "false"),
                            (("application", "status"), "DRAFT")):
            with self.subTest(path=path, value=value):
                record = synthetic_record()
                record[path[0]][path[1]] = value
                self.assertInvalid(record)

    def test_ambiguous_fields_and_soft_text_limits_remain_open(self):
        for salary in (None, "Negociavel", 1234.5, {"syntheticValue": 1234}, ["A definir"]):
            record = synthetic_record()
            record["job"].update(salary=salary, workSchedule="Jornada a definir", employmentType="Outro vinculo")
            record["metadata"]["analyzedAt"] = "2026-01-02"
            record["analysis"]["recommendationReason"] = "Texto sintetico. " * 30
            self.assertValid(record)


if __name__ == "__main__":
    unittest.main()
