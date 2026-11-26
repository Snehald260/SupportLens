import unittest
from run import assess


class EvaluationTest(unittest.TestCase):
    def test_retrieval_success_is_distinct_from_generation_failure(self):
        result = assess({"source": "a.md", "keywords": [["authorized"]]}, {
            "answer": "Unknown", "grounded": False, "citations": [],
            "retrievedPassages": [{"source": "a.md"}]})
        self.assertTrue(result["retrievalHit"])
        self.assertFalse(result["keywordPass"])

    def test_abstention_cannot_include_citations(self):
        result = assess({"source": None, "keywords": []}, {
            "grounded": False, "citations": [{"source": "a.md"}]})
        self.assertFalse(result["correctAbstention"])


if __name__ == "__main__":
    unittest.main()
