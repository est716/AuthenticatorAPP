"""檢查 Android 11 與 12 以上的備份與系統移轉排除規則。"""

from pathlib import Path
import unittest
import xml.etree.ElementTree as ET


MAIN = Path(__file__).resolve().parents[1] / "android/app/src/main"
ANDROID = "{http://schemas.android.com/apk/res/android}"
DOMAINS = {
    "root", "file", "database", "sharedpref", "external",
    "device_root", "device_file", "device_database", "device_sharedpref",
}


class BackupRulesTest(unittest.TestCase):
    def test_manifest(self):
        app = ET.parse(MAIN / "AndroidManifest.xml").find("application")
        self.assertEqual(app.get(ANDROID + "allowBackup"), "false")
        self.assertEqual(app.get(ANDROID + "fullBackupContent"), "@xml/backup_rules")
        self.assertEqual(app.get(ANDROID + "dataExtractionRules"), "@xml/data_extraction_rules")
        self.assertNotIn(ANDROID + "backupAgent", app.attrib)

    def check_exclusions(self, rules):
        self.assertCountEqual([entry.get("domain") for entry in rules], DOMAINS)
        for entry in rules:
            self.assertEqual(entry.tag, "exclude")
            self.assertEqual(entry.get("path"), ".")

    def test_android_11(self):
        rules = ET.parse(MAIN / "res/xml/backup_rules.xml").getroot()
        self.assertEqual(rules.tag, "full-backup-content")
        self.check_exclusions(rules)

    def test_android_12_and_newer(self):
        rules = ET.parse(MAIN / "res/xml/data_extraction_rules.xml").getroot()
        self.assertEqual(rules.tag, "data-extraction-rules")
        self.assertCountEqual([item.tag for item in rules], ["cloud-backup", "device-transfer"])
        for mode in rules:
            with self.subTest(mode=mode.tag):
                self.check_exclusions(mode)


if __name__ == "__main__":
    unittest.main()
