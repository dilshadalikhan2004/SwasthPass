package com.nexa.demo

import com.nexa.demo.docai.DocumentClassifier.MedicalDocumentType
import com.nexa.demo.docai.DocumentEvaluationFramework
import com.nexa.demo.docai.DocumentEvaluationFramework.EvaluationCase
import com.nexa.demo.docai.DocumentEvaluationFramework.GroundTruthField
import com.nexa.demo.docai.DocumentEvaluationFramework.ScriptType
import com.nexa.demo.docai.DocumentSchemas.BillLineItem
import com.nexa.demo.docai.DocumentSchemas.DischargeSummaryData
import com.nexa.demo.docai.DocumentSchemas.EyeMeasure
import com.nexa.demo.docai.DocumentSchemas.EyePrescriptionData
import com.nexa.demo.docai.DocumentSchemas.EyePrescriptionSection
import com.nexa.demo.docai.DocumentSchemas.LabTestItem
import com.nexa.demo.docai.DocumentSchemas.LaboratoryReportData
import com.nexa.demo.docai.DocumentSchemas.MedicalBillData
import com.nexa.demo.docai.DocumentSchemas.MedicationItem
import com.nexa.demo.docai.DocumentSchemas.MedicationPrescriptionData
import com.nexa.demo.docai.DocumentSchemas.StructuredDocumentPayload
import com.nexa.demo.docai.ImagePreprocessor
import com.nexa.demo.docai.OcrLayoutEngine.NormalizedBox
import com.nexa.demo.docai.OcrLayoutEngine.OcrRegion
import org.junit.Assert.*
import org.junit.Test

class DocumentEvaluationBenchmarkTest {

    @Test
    fun `evaluate printed and handwritten medical benchmark corpus separating script and doc type`() {
        val cases = listOf(
            // 1. Printed Eye Prescription (shuffled column OCR, OD/OS sign check)
            EvaluationCase(
                caseId = "eye_printed_01",
                docType = MedicalDocumentType.EYE_PRESCRIPTION,
                scriptType = ScriptType.PRINTED,
                language = "en",
                pageCount = 1,
                expectedOrderedText = "Executive Optical\n\nOD | -1.00 | -0.25 | 80\nOS | -0.75 | -0.75 | 180",
                expectedTableRows = listOf("OD | -1.00 | -0.25 | 80", "OS | -0.75 | -0.75 | 180"),
                expectedFields = listOf(
                    GroundTruthField("eye.new.od.sph", "-1.00", isCritical = true, expectUncertain = false),
                    GroundTruthField("eye.new.od.cyl", "-0.25", isCritical = true, expectUncertain = false),
                    GroundTruthField("eye.new.od.axis", "80", isCritical = true, expectUncertain = false),
                    GroundTruthField("eye.new.os.sph", "-0.75", isCritical = true, expectUncertain = false),
                    GroundTruthField("eye.new.os.axis", "180", isCritical = true, expectUncertain = false)
                ),
                pagesRegions = listOf(
                    listOf(
                        OcrRegion("-0.25", 0.96f, NormalizedBox(210f, 100f, 50f, 20f)),
                        OcrRegion("80", 0.97f, NormalizedBox(310f, 100f, 30f, 20f)),
                        OcrRegion("OD", 0.98f, NormalizedBox(20f, 100f, 35f, 20f)),
                        OcrRegion("-1.00", 0.97f, NormalizedBox(110f, 100f, 50f, 20f)),
                        OcrRegion("Optical", 0.96f, NormalizedBox(115f, 20f, 70f, 20f)),
                        OcrRegion("Executive", 0.96f, NormalizedBox(20f, 20f, 88f, 20f)),
                        OcrRegion("180", 0.95f, NormalizedBox(310f, 130f, 35f, 20f)),
                        OcrRegion("OS", 0.98f, NormalizedBox(20f, 130f, 35f, 20f)),
                        OcrRegion("-0.75", 0.96f, NormalizedBox(110f, 130f, 50f, 20f)),
                        OcrRegion("-0.75", 0.95f, NormalizedBox(210f, 130f, 50f, 20f))
                    )
                ),
                extractedPayload = StructuredDocumentPayload(
                    documentTypeId = MedicalDocumentType.EYE_PRESCRIPTION.id,
                    eyeRx = EyePrescriptionData(
                        facility = "Executive Optical",
                        newPrescription = EyePrescriptionSection(
                            od = EyeMeasure(sph = "-1.00", cyl = "-0.25", axis = "80"),
                            os = EyeMeasure(sph = "-0.75", cyl = "-0.75", axis = "180")
                        )
                    )
                )
            ),

            // 2. Printed Lab Report (multi-column table + 1 missing unit)
            EvaluationCase(
                caseId = "lab_printed_01",
                docType = MedicalDocumentType.LABORATORY_REPORT,
                scriptType = ScriptType.PRINTED,
                language = "en",
                pageCount = 1,
                expectedOrderedText = "City Lab Report\n\nHemoglobin | 14.7 | g/dL | 13.0-18.0\nGlucose | 108 | 70-99",
                expectedTableRows = listOf("Hemoglobin | 14.7 | g/dL | 13.0-18.0"),
                expectedFields = listOf(
                    GroundTruthField("lab.test[0].result", "14.7", isCritical = true, expectUncertain = false),
                    GroundTruthField("lab.test[0].unit", "g/dL", isCritical = true, expectUncertain = false),
                    GroundTruthField("lab.test[1].result", "108", isCritical = true, expectUncertain = true)
                ),
                pagesRegions = listOf(
                    listOf(
                        OcrRegion("g/dL", 0.96f, NormalizedBox(260f, 90f, 45f, 20f)),
                        OcrRegion("Hemoglobin", 0.97f, NormalizedBox(20f, 90f, 100f, 20f)),
                        OcrRegion("13.0-18.0", 0.95f, NormalizedBox(360f, 90f, 80f, 20f)),
                        OcrRegion("14.7", 0.98f, NormalizedBox(180f, 90f, 40f, 20f)),
                        OcrRegion("City Lab Report", 0.96f, NormalizedBox(20f, 20f, 150f, 20f)),
                        OcrRegion("Glucose", 0.95f, NormalizedBox(20f, 120f, 75f, 20f)),
                        OcrRegion("108", 0.94f, NormalizedBox(180f, 120f, 35f, 20f)),
                        OcrRegion("70-99", 0.94f, NormalizedBox(360f, 120f, 55f, 20f))
                    )
                ),
                extractedPayload = StructuredDocumentPayload(
                    documentTypeId = MedicalDocumentType.LABORATORY_REPORT.id,
                    labReport = LaboratoryReportData(
                        laboratoryInfo = "City Lab Report",
                        tests = listOf(
                            LabTestItem("Hemoglobin", "14.7", "g/dL", "13.0-18.0"),
                            LabTestItem("Glucose", "108", "", "70-99")
                        )
                    )
                )
            ),

            // 3. Multi-page Discharge Summary (2 pages + missing info)
            EvaluationCase(
                caseId = "discharge_printed_multipage",
                docType = MedicalDocumentType.DISCHARGE_SUMMARY,
                scriptType = ScriptType.PRINTED,
                language = "en",
                pageCount = 2,
                expectedOrderedText = "--- PAGE 1 ---\nDISCHARGE SUMMARY\nAdmission Date: 2026-01-10\nDischarge Date: 2026-01-14\n\n--- PAGE 2 ---\nFinal Diagnosis: Acute Gastritis\nFollow-up in 7 days",
                expectedTableRows = emptyList(),
                expectedFields = listOf(
                    GroundTruthField("ds.admissionDate", "2026-01-10", expectUncertain = false),
                    GroundTruthField("ds.dischargeDate", "2026-01-14", expectUncertain = false),
                    GroundTruthField("ds.diagnosis", "Acute Gastritis", isCritical = true, expectUncertain = false)
                ),
                pagesRegions = listOf(
                    listOf(
                        OcrRegion("DISCHARGE SUMMARY", 0.97f, NormalizedBox(20f, 20f, 200f, 20f), 1),
                        OcrRegion("Admission Date: 2026-01-10", 0.95f, NormalizedBox(20f, 50f, 240f, 20f), 1),
                        OcrRegion("Discharge Date: 2026-01-14", 0.96f, NormalizedBox(20f, 80f, 240f, 20f), 1)
                    ),
                    listOf(
                        OcrRegion("Final Diagnosis: Acute Gastritis", 0.95f, NormalizedBox(20f, 20f, 260f, 20f), 2),
                        OcrRegion("Follow-up in 7 days", 0.94f, NormalizedBox(20f, 50f, 180f, 20f), 2)
                    )
                ),
                extractedPayload = StructuredDocumentPayload(
                    documentTypeId = MedicalDocumentType.DISCHARGE_SUMMARY.id,
                    dischargeSummary = DischargeSummaryData(
                        admissionDate = "2026-01-10",
                        dischargeDate = "2026-01-14",
                        documentedDiagnosis = "Acute Gastritis",
                        followUpInstructions = "Follow-up in 7 days"
                    )
                )
            ),

            // 4. Handwritten Prescription (low confidence cursive + unreadable dosage -> must flag uncertainty, 0% false confidence)
            EvaluationCase(
                caseId = "rx_handwritten_01",
                docType = MedicalDocumentType.HANDWRITTEN_PRESCRIPTION,
                scriptType = ScriptType.HANDWRITTEN,
                language = "en+hi",
                pageCount = 1,
                expectedOrderedText = "Rx\nTab Azithro 500mg\nOD x 3d",
                expectedTableRows = emptyList(),
                expectedFields = listOf(
                    GroundTruthField("rx.med[0].name", "Tab Azithro", isCritical = true, expectUncertain = true),
                    GroundTruthField("rx.med[0].strength", "500mg", isCritical = true, expectUncertain = true),
                    GroundTruthField("rx.med[0].dosage", "[UNREADABLE]", isCritical = true, expectUncertain = true)
                ),
                pagesRegions = listOf(
                    listOf(
                        OcrRegion("Rx", 0.62f, NormalizedBox(20f, 20f, 30f, 20f)),
                        OcrRegion("Tab Azithro 500mg", 0.48f, NormalizedBox(20f, 55f, 180f, 22f)),
                        OcrRegion("OD x 3d", 0.51f, NormalizedBox(20f, 90f, 90f, 20f))
                    )
                ),
                extractedPayload = StructuredDocumentPayload(
                    documentTypeId = MedicalDocumentType.HANDWRITTEN_PRESCRIPTION.id,
                    medicationRx = MedicationPrescriptionData(
                        isHandwritten = true,
                        medications = listOf(
                            MedicationItem(
                                medicineName = "Tab Azithro",
                                strength = "500mg",
                                dosage = "[UNREADABLE]",
                                frequency = "OD"
                            )
                        )
                    )
                ),
                userHint = "handwritten prescription"
            ),

            // 5. Medical Bill / Invoice (tabular prices + arithmetic mismatch flagged)
            EvaluationCase(
                caseId = "bill_printed_01",
                docType = MedicalDocumentType.MEDICAL_BILL_INVOICE,
                scriptType = ScriptType.PRINTED,
                language = "en",
                pageCount = 1,
                expectedOrderedText = "TAX INVOICE #INV-101\n\nCBC Panel | 450.00\nTotal Amount | 500.00",
                expectedTableRows = listOf("CBC Panel | 450.00", "Total Amount | 500.00"),
                expectedFields = listOf(
                    GroundTruthField("bill.provider", "TAX INVOICE #INV-101", expectUncertain = false),
                    GroundTruthField("bill.totalAmount", "500.00", isCritical = true, expectUncertain = true)
                ),
                pagesRegions = listOf(
                    listOf(
                        OcrRegion("TAX INVOICE #INV-101", 0.96f, NormalizedBox(20f, 20f, 200f, 20f)),
                        OcrRegion("450.00", 0.97f, NormalizedBox(260f, 80f, 60f, 20f)),
                        OcrRegion("CBC Panel", 0.96f, NormalizedBox(20f, 80f, 100f, 20f)),
                        OcrRegion("Total Amount", 0.96f, NormalizedBox(20f, 110f, 120f, 20f)),
                        OcrRegion("500.00", 0.96f, NormalizedBox(260f, 110f, 60f, 20f))
                    )
                ),
                extractedPayload = StructuredDocumentPayload(
                    documentTypeId = MedicalDocumentType.MEDICAL_BILL_INVOICE.id,
                    medicalBill = MedicalBillData(
                        provider = "TAX INVOICE #INV-101",
                        items = listOf(BillLineItem("CBC Panel", lineTotal = "450.00")),
                        totalAmount = "500.00"
                    )
                )
            )
        )

        val results = cases.map { DocumentEvaluationFramework.evaluateCase(it) }
        val printedAgg = DocumentEvaluationFramework.aggregate(
            "Printed",
            results.filter { it.scriptType == ScriptType.PRINTED }
        )
        val handwrittenAgg = DocumentEvaluationFramework.aggregate(
            "Handwritten",
            results.filter { it.scriptType == ScriptType.HANDWRITTEN }
        )

        println("=== SWASTHPASS STAGE 10 EVALUATION (SYNTHETIC CORPUS) ===")
        println("Printed (${printedAgg.caseCount} cases): baselineCER=${"%.3f".format(printedAgg.meanBaselineCer)} -> upgradedCER=${"%.3f".format(printedAgg.meanUpgradedCer)}, baselineWER=${"%.3f".format(printedAgg.meanBaselineWer)} -> upgradedWER=${"%.3f".format(printedAgg.meanUpgradedWer)}, fieldAcc=${"%.2f".format(printedAgg.meanFieldAccuracy)}, critAcc=${"%.2f".format(printedAgg.meanCriticalFieldAccuracy)}, tableAcc=${"%.2f".format(printedAgg.meanTableAccuracy)}, uncertaintyDet=${"%.2f".format(printedAgg.meanUncertaintyDetection)}, falseConf=${"%.2f".format(printedAgg.meanFalseConfidenceRate)}, timeMs=${"%.2f".format(printedAgg.totalProcessingTimeMs)}")
        println("Handwritten (${handwrittenAgg.caseCount} cases): CER=${"%.3f".format(handwrittenAgg.meanUpgradedCer)}, WER=${"%.3f".format(handwrittenAgg.meanUpgradedWer)}, fieldAcc=${"%.2f".format(handwrittenAgg.meanFieldAccuracy)}, uncertaintyDet=${"%.2f".format(handwrittenAgg.meanUncertaintyDetection)}, falseConf=${"%.2f".format(handwrittenAgg.meanFalseConfidenceRate)}, timeMs=${"%.2f".format(handwrittenAgg.totalProcessingTimeMs)}")

        // Verify layout reconstruction strictly improves reading-order CER/WER on shuffled tables
        val eyeResult = results.first { it.caseId == "eye_printed_01" }
        assertTrue(eyeResult.upgradedCer < eyeResult.baselineCer)
        assertTrue(eyeResult.upgradedWer < eyeResult.baselineWer)
        assertEquals(1.0, printedAgg.meanTableAccuracy, 0.001)

        // Verify 100% uncertainty detection and 0% false confidence across both printed & handwritten
        assertEquals(1.0, printedAgg.meanUncertaintyDetection, 0.001)
        assertEquals(0.0, printedAgg.meanFalseConfidenceRate, 0.001)
        assertEquals(1.0, handwrittenAgg.meanUncertaintyDetection, 0.001)
        assertEquals(0.0, handwrittenAgg.meanFalseConfidenceRate, 0.001)
    }
}
