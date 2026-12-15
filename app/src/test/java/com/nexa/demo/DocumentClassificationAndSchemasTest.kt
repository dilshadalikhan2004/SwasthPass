package com.nexa.demo

import com.nexa.demo.docai.DocumentClassifier
import com.nexa.demo.docai.DocumentClassifier.MedicalDocumentType
import com.nexa.demo.docai.DocumentSchemas
import org.junit.Assert.*
import org.junit.Test

class DocumentClassificationAndSchemasTest {

    @Test
    fun `classifier detects all major printed medical document types accurately`() {
        val eyeText = """
            Executive Optical Clinic
            OD: SPH -1.00 / CYL -0.25 x 80  VA 20/20
            OS: SPH -0.75 / CYL -0.75 x 180
            Diagnosis: Myopic Astigmatism
        """.trimIndent()
        val eyeRes = DocumentClassifier.classify(eyeText)
        assertEquals(MedicalDocumentType.EYE_PRESCRIPTION, eyeRes.documentType)
        assertFalse(eyeRes.isUncertain)

        val labText = """
            CITY DIAGNOSTIC LABORATORY
            Sample Date: 2026-02-10   Report Date: 2026-02-11
            Test Name         Result    Unit    Reference Range
            Hemoglobin        14.7      g/dL    13.0-18.0
            WBC               7.8       k/uL    4.5-11.0
            Glucose           118       mg/dL   70-99   High
        """.trimIndent()
        val labRes = DocumentClassifier.classify(labText)
        assertEquals(MedicalDocumentType.LABORATORY_REPORT, labRes.documentType)
        assertFalse(labRes.isUncertain)

        val rxText = """
            Dr. R. Sharma, MD
            Rx
            Tab. Amoxicillin 500 mg — 1 tab twice daily after meals for 7 days
            Cap. Omeprazole 20 mg — once daily before food
        """.trimIndent()
        val rxRes = DocumentClassifier.classify(rxText)
        assertEquals(MedicalDocumentType.GENERAL_PRESCRIPTION, rxRes.documentType)
        assertFalse(rxRes.isUncertain)

        val dischargeText = """
            DISCHARGE SUMMARY
            Admission Date: 2026-01-10
            Discharge Date: 2026-01-14
            Final Diagnosis: Acute Appendicitis
            Procedures Performed: Laparoscopic Appendectomy
            Hospital Course: Uneventful recovery. Follow-up in 7 days.
        """.trimIndent()
        val dischargeRes = DocumentClassifier.classify(dischargeText)
        assertEquals(MedicalDocumentType.DISCHARGE_SUMMARY, dischargeRes.documentType)
        assertFalse(dischargeRes.isUncertain)

        val billText = """
            TAX INVOICE #INV-4092
            Qty 2  CBC Panel   Unit Price ₹450.00
            Subtotal: ₹900.00
            GST: ₹45.00
            Total Amount Paid: ₹945.00
        """.trimIndent()
        val billRes = DocumentClassifier.classify(billText)
        assertEquals(MedicalDocumentType.MEDICAL_BILL_INVOICE, billRes.documentType)
        assertFalse(billRes.isUncertain)

        val certText = """
            MEDICAL CERTIFICATE
            This is to certify that Mr. Juan Cruz was examined and advised rest for 3 days.
            Fit to resume work on 2026-03-01.
        """.trimIndent()
        val certRes = DocumentClassifier.classify(certText)
        assertEquals(MedicalDocumentType.MEDICAL_CERTIFICATE, certRes.documentType)
        assertFalse(certRes.isUncertain)
    }

    @Test
    fun `classifier detects handwritten prescriptions and flags uncertain inputs`() {
        val hwRes = DocumentClassifier.classify(
            ocrText = "Rx Tab Azithro 500mg OD x 3d",
            userHint = "handwritten prescription from clinic",
            lowConfidenceRegionRatio = 0.6f,
            ocrRegionCount = 4
        )
        assertEquals(MedicalDocumentType.HANDWRITTEN_PRESCRIPTION, hwRes.documentType)

        val ambiguous = DocumentClassifier.classify("Note from clinic visit yesterday")
        assertTrue(ambiguous.isUncertain)
        assertTrue(ambiguous.needsUserSelection)
    }

    @Test
    fun `tie-breaker response parser maps valid ids and handles uncertain`() {
        assertEquals(
            MedicalDocumentType.EYE_PRESCRIPTION,
            DocumentClassifier.parseLlmTieBreakerResponse("TYPE: eye_prescription\nREASON: OD/OS refraction")
        )
        assertNull(DocumentClassifier.parseLlmTieBreakerResponse("TYPE: uncertain"))
    }

    @Test
    fun `schemas build type-specific prompts and parse fenced json preserving exact values`() {
        for (type in MedicalDocumentType.values()) {
            val prompt = DocumentSchemas.buildExtractionPrompt(type, "sample ocr", "2026-12-15")
            assertTrue("Prompt should include safety rules for $type", prompt.contains("STRICT SAFETY RULES"))
        }

        val rawEyeOutput = """
            Here is the extracted JSON:
            ```json
            {
              "patientDetails": "Sample Patient",
              "examinationDate": "2026-01-05",
              "doctorName": "Dr. Vicente",
              "facility": "EO Mactan",
              "previousPrescription": {
                "od": { "sph": "pl", "cyl": "-0.75", "axis": "80" },
                "os": { "sph": "-0.25", "cyl": "-0.50", "axis": "105" }
              },
              "newPrescription": {
                "od": { "sph": "-1.00", "cyl": "-0.25", "axis": "80", "visualAcuity": "0.7" },
                "os": { "sph": "-0.75", "cyl": "-0.75", "axis": "180", "visualAcuity": "0.6" }
              },
              "examinationFindings": "Myopic Astigmatism",
              "otherObservations": "Wear Rx Glasses"
            }
            ```
        """.trimIndent()

        val parsedEye = DocumentSchemas.parseStructuredExtractionJson(
            MedicalDocumentType.EYE_PRESCRIPTION,
            rawEyeOutput
        )
        assertNotNull(parsedEye?.eyeRx)
        assertEquals("pl", parsedEye!!.eyeRx!!.previousPrescription.od.sph)
        assertEquals("-1.00", parsedEye.eyeRx!!.newPrescription.od.sph)
        assertEquals("180", parsedEye.eyeRx!!.newPrescription.os.axis)

        val rawLabOutput = """
            {
              "patientName": "Patient A",
              "reportDate": "2026-02-11",
              "tests": [
                { "testName": "Hemoglobin", "result": "14.7", "unit": "g/dL", "referenceRange": "13.0-18.0", "abnormalFlag": "Normal" }
              ]
            }
        """.trimIndent()
        val parsedLab = DocumentSchemas.parseStructuredExtractionJson(
            MedicalDocumentType.LABORATORY_REPORT,
            rawLabOutput
        )
        assertEquals("14.7", parsedLab?.labReport?.tests?.firstOrNull()?.result)
        assertEquals("g/dL", parsedLab?.labReport?.tests?.firstOrNull()?.unit)

        assertNull(DocumentSchemas.parseStructuredExtractionJson(MedicalDocumentType.MEDICAL_BILL_INVOICE, "Not json at all"))
    }
}
