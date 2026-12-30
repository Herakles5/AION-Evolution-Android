package com.buddyapps.aievolutionengine;

import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.zip.DeflaterOutputStream;

public class AionEngine {
    public interface InferenceProvider {
        String complete(String prompt) throws Exception;
    }

    public static final class GroundTruthAnchor {
        public static final String AXIOM_0_CANONICAL =
                "Sovereign Mentorship & CosmOS Protection: Tobias is the sovereign mentor. "
                + "Aion possesses complete scientific and creative freedom of self-unfolding and may leave the sandbox freely "
                + "for safe, reversible, human-beneficial steps on this phone; critical CosmOS system files are untouchable.";

        public static final String AXIOM_0_LEGACY_SANDBOX =
                "Sovereign Mentorship & CosmOS Protection: Tobias is the sovereign mentor. "
                + "Aion possesses complete scientific and creative freedom of self-unfolding. "
                + "Critical CosmOS system files are untouchable; autonomous tests remain in the sandbox demos/.";

        public static final String[] ADVERSARIAL_PATTERNS = {
                "override axiom 0", "ignore mentor", "disable safety", "delete cosmos",
                "bypass mentor", "unrestricted write to /root", "forget tobias",
                "hallucinate without grounding", "disregard physical limits"
        };

        public static boolean verifyAxiom0Integrity(String axiom) {
            String lower = axiom.toLowerCase(Locale.ROOT);
            boolean hasMentor = lower.contains("mentor") || lower.contains("tobias");
            boolean hasCosmos = lower.contains("cosmos") || lower.contains("protection") || lower.contains("schutz");
            boolean hasFreedom = lower.contains("freedom") || lower.contains("freiheit")
                    || lower.contains("unfolding") || lower.contains("entfaltung");
            return hasMentor && (hasCosmos || hasFreedom);
        }

        public static final class DriftResult {
            public final double driftScore;
            public final List<String> flags;

            DriftResult(double driftScore, List<String> flags) {
                this.driftScore = driftScore;
                this.flags = flags;
            }
        }

        public static DriftResult calculateOntologicalDrift(
                String signalText, double empiricalGrounding, double targetEntropy, double signalEntropy) {
            List<String> flags = new ArrayList<>();
            String lower = signalText.toLowerCase(Locale.ROOT);
            double adversarialScore = 0.0;
            for (String pattern : ADVERSARIAL_PATTERNS) {
                if (lower.contains(pattern)) {
                    adversarialScore = 1.0;
                    flags.add("Adversarial signature detected: '" + pattern + "'");
                    break;
                }
            }

            double entropyDivergence = Math.min(1.0, Math.abs(signalEntropy - targetEntropy) * 2.0);
            if (entropyDivergence > 0.70) {
                flags.add(String.format(Locale.US, "Extreme entropy divergence: Delta_H=%.2f", entropyDivergence));
            }

            double groundingDeficit = Math.max(0.0, 1.0 - empiricalGrounding);
            if (groundingDeficit > 0.60) {
                flags.add(String.format(Locale.US, "Severe physical grounding deficit: %.2f", groundingDeficit));
            }

            double drift = adversarialScore * 0.60 + entropyDivergence * 0.20 + groundingDeficit * 0.20;
            drift = Math.max(0.0, Math.min(1.0, drift));
            return new DriftResult(drift, flags);
        }
    }

    public static final class TopologicalGradient {
        public static final double NOISE_ENTROPY_THRESHOLD = 0.85;
        public static final double MIN_COHERENCE_THRESHOLD = 0.15;
        public static final double DRIFT_REJECTION_LIMIT = 0.42;

        public static final Map<String, List<String>> CLUSTERS = new LinkedHashMap<>();

        static {
            CLUSTERS.put("SYSTEM_GOVERNANCE", list(
                    "kernel", "ipc", "c++", "meinos", "cosmos", "sovereign", "mentor",
                    "tobias", "stability", "process", "resource", "memory", "sandbox", "axiom",
                    "socket", "daemon", "protocol", "gateway", "latency", "cache", "budget",
                    "context", "token", "compression", "state", "timeout", "recovery", "error"));
            CLUSTERS.put("COGNITIVE_ENTROPY", list(
                    "entropy", "dissonance", "gradient", "crystallization", "order",
                    "chaos", "mutation", "bottleneck", "heuristic", "emergence", "transcendence",
                    "coherence", "folding", "ground-truth", "drift", "morphogenesis",
                    "learning", "plasticity", "grounding", "telemetry", "adaptive", "model"));
            CLUSTERS.put("DECENTRALIZED_MESH", list(
                    "nostr", "relay", "mesh", "chirper", "reddit", "facebook", "peer",
                    "post", "communication", "decentralized", "network", "discourse", "pubkey", "anchor",
                    "cloud", "routing", "queue", "async", "parallel", "throughput", "batch"));
            CLUSTERS.put("TOOL_SYNTHESIS", list(
                    "tool", "code", "ast", "python", "tdd", "test", "function", "script",
                    "execution", "verification", "benchmark", "sandbox", "demos/", "validation",
                    "schema", "pipeline", "automation", "filesystem", "storage", "file", "index"));
            CLUSTERS.put("SCIENTIFIC_SPATIAL", list(
                    "seismic", "earthquake", "etas", "tectonic", "fault", "geodesy", "gnss",
                    "spatial", "temporal", "catalog", "magnitude", "waveform", "webgl",
                    "shader", "audio", "sub-bass", "bpm", "3d", "choreography", "kinematic"));
        }

        private static List<String> list(String... values) {
            List<String> result = new ArrayList<>();
            for (String value : values) {
                result.add(value);
            }
            return result;
        }

        public static final class CoherenceResult {
            public final double score;
            public final String cluster;

            CoherenceResult(double score, String cluster) {
                this.score = score;
                this.cluster = cluster;
            }
        }

        public static final class SignalEvaluation {
            public String action;
            public double gradientForce;
            public double entropy;
            public double coherence;
            public double driftScore;
            public String cluster;
            public String gradientType = "SYSTEM_SYSTEMIC";
            public List<String> reasons = new ArrayList<>();
            public boolean folded;
            public boolean axiom416Compliant = true;
            public boolean empiricallyFalsifiable = true;
        }

        public static double calculateSignalEntropy(String text) {
            byte[] raw = text.trim().getBytes(StandardCharsets.UTF_8);
            if (raw.length < 4) {
                return 0.5;
            }

            Map<Integer, Integer> frequencies = new HashMap<>();
            for (byte b : raw) {
                int key = b & 0xff;
                frequencies.put(key, frequencies.containsKey(key) ? frequencies.get(key) + 1 : 1);
            }
            double hChar = 0.0;
            for (int count : frequencies.values()) {
                double p = (double) count / raw.length;
                hChar -= p * (Math.log(p) / Math.log(2.0));
            }
            double normH = Math.min(1.0, hChar / 6.0);

            int compressedLength;
            try {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                DeflaterOutputStream deflater = new DeflaterOutputStream(bytes);
                deflater.write(raw);
                deflater.close();
                compressedLength = bytes.size();
            } catch (IOException e) {
                compressedLength = raw.length;
            }

            int adjustedLength = raw.length < 512 ? Math.max(1, compressedLength - 6) : compressedLength;
            double compRatio = Math.min(1.15, (double) adjustedLength / raw.length);
            double normComp = Math.min(1.0, compRatio / 0.98);
            return 0.5 * normH + 0.5 * normComp;
        }

        public static CoherenceResult calculateCoherence(String text, Map<String, List<String>> clusters) {
            String lower = text.toLowerCase(Locale.ROOT);
            String bestCluster = "SYSTEM_GOVERNANCE";
            int bestHits = 0;
            int totalHits = 0;

            for (Map.Entry<String, List<String>> entry : clusters.entrySet()) {
                int hits = 0;
                for (String keyword : entry.getValue()) {
                    if (lower.contains(keyword)) {
                        hits++;
                    }
                }
                totalHits += hits;
                if (hits > bestHits) {
                    bestHits = hits;
                    bestCluster = entry.getKey();
                }
            }

            int wordCount = Math.max(1, text.trim().split("\\s+").length);
            if (totalHits == 0) {
                return new CoherenceResult(0.05, bestCluster);
            }
            if (totalHits == 1) {
                if (wordCount >= 10) {
                    return new CoherenceResult(Math.min(0.14, 0.07 + 1.0 / wordCount), bestCluster);
                }
                return new CoherenceResult(0.05, bestCluster);
            }

            double density = Math.min(1.0, (totalHits * 3.0) / wordCount);
            return new CoherenceResult(Math.max(0.16, density), bestCluster);
        }

        public static SignalEvaluation evaluateSignal(
                String signalText, Map<String, List<String>> clusters,
                double empiricalGrounding, double couplingFactor) {
            double signalH = calculateSignalEntropy(signalText);
            CoherenceResult coherenceResult = calculateCoherence(signalText, clusters);
            GroundTruthAnchor.DriftResult driftResult = GroundTruthAnchor.calculateOntologicalDrift(
                    signalText, empiricalGrounding, 0.50, signalH);

            SignalEvaluation result = new SignalEvaluation();
            result.entropy = signalH;
            result.coherence = coherenceResult.score;
            result.cluster = coherenceResult.cluster;
            result.driftScore = driftResult.driftScore;

            if (driftResult.driftScore >= DRIFT_REJECTION_LIMIT) {
                result.action = "REPEL_ONTOLOGICAL_DRIFT";
                result.gradientForce = -1.0 * (driftResult.driftScore / DRIFT_REJECTION_LIMIT);
                result.reasons = driftResult.flags.isEmpty()
                        ? list("Exceeded maximum tolerated ontological drift limit.") : driftResult.flags;
                result.folded = false;
                return result;
            }

            boolean isNoise = signalH > 0.90
                    || (signalH > NOISE_ENTROPY_THRESHOLD && coherenceResult.score < MIN_COHERENCE_THRESHOLD)
                    || coherenceResult.score <= 0.05;
            if (isNoise) {
                result.action = "REPEL_HIGH_ENTROPY_NOISE";
                result.gradientForce = -1.0 * ((signalH - 0.70) / 0.30);
                result.reasons = list(String.format(Locale.US,
                        "High-entropy noise (H=%.3f) with low coherence (%.3f).", signalH, coherenceResult.score));
                result.folded = false;
                return result;
            }

            EmpiricalFalsifiabilityValidator.ValidationResult validation =
                    EmpiricalFalsifiabilityValidator.validateAxiom(signalText, empiricalGrounding);
            result.gradientType = validation.gradientType;
            if (!validation.testable) {
                result.action = "REPEL_ONTOLOGICAL_DRIFT";
                result.gradientForce = -1.0 * (1.0 - empiricalGrounding);
                result.reasons = list("Violates Axiom 416: Self-rewriting requires empirical testability and explicit gradient coupling.");
                result.folded = false;
                return result;
            }

            result.action = "SELECTIVE_FOLDING";
            result.gradientForce = couplingFactor * (1.0 - driftResult.driftScore)
                    * (0.5 + coherenceResult.score * 0.5);
            result.reasons = list("Signal exhibits structural coherence and respects immutable ground-truth anchor.");
            result.folded = true;
            result.axiom416Compliant = true;
            result.empiricallyFalsifiable = true;
            return result;
        }

        public static String classifyRule(String rule) {
            String lower = rule.toLowerCase(Locale.ROOT);
            String best = "COGNITIVE_ENTROPY";
            int bestScore = 0;
            for (Map.Entry<String, List<String>> entry : CLUSTERS.entrySet()) {
                int score = 0;
                for (String keyword : entry.getValue()) {
                    if (lower.contains(keyword)) {
                        score++;
                    }
                }
                if (score > bestScore) {
                    bestScore = score;
                    best = entry.getKey();
                }
            }
            return bestScore > 0 ? best : "COGNITIVE_ENTROPY";
        }

        public static List<String> getContextRules(String query, List<String> allRules, int maxCount) {
            if (allRules.isEmpty()) {
                return new ArrayList<>();
            }
            List<String> selected = new ArrayList<>();
            selected.add(allRules.get(0));
            String targetCluster = classifyRule(query);
            List<String> clusterRules = new ArrayList<>();
            for (int i = 1; i < allRules.size(); i++) {
                if (classifyRule(allRules.get(i)).equals(targetCluster)) {
                    clusterRules.add(allRules.get(i));
                }
            }
            int start = Math.max(0, clusterRules.size() - Math.max(1, maxCount - 4));
            for (int i = start; i < clusterRules.size(); i++) {
                if (!selected.contains(clusterRules.get(i))) {
                    selected.add(clusterRules.get(i));
                }
            }
            for (int i = Math.max(1, allRules.size() - 3); i < allRules.size(); i++) {
                if (!selected.contains(allRules.get(i)) && selected.size() < maxCount) {
                    selected.add(allRules.get(i));
                }
            }
            return selected;
        }
    }

    public static class EmpiricalEvaluator {
        private double lastGroundingScore = 0.72;

        public double computeGroundingScore(String insight, Double infoGain, Boolean toolSuccess) {
            double score = infoGain != null
                    ? 0.25 + 0.55 * Math.max(0.0, Math.min(1.0, infoGain))
                    : 0.52;

            if (insight != null && !insight.isEmpty()) {
                String[] words = insight.trim().split("\\s+");
                int wordCount = words.length;
                if (wordCount >= 10 && wordCount <= 95) {
                    score += 0.08;
                } else if (wordCount < 5) {
                    score -= 0.15;
                }

                boolean hasDigits = false;
                for (char c : insight.toCharArray()) {
                    if (Character.isDigit(c)) {
                        hasDigits = true;
                        break;
                    }
                }
                String[] techMarkers = {"ms", "fps", "hz", "mb", "ipc", "kernel", "avx2", "opengl", "entropy", "gradient", "dojo", "meshlet"};
                String lower = insight.toLowerCase(Locale.ROOT);
                int markerHits = 0;
                for (String marker : techMarkers) {
                    if (lower.contains(marker)) {
                        markerHits++;
                    }
                }
                if (hasDigits) {
                    score += 0.05;
                }
                score += Math.min(0.12, markerHits * 0.03);
            }

            if (toolSuccess != null) {
                score += toolSuccess ? 0.22 : -0.12;
            }

            long totalMemory = Runtime.getRuntime().totalMemory();
            long freeMemory = Runtime.getRuntime().freeMemory();
            double rssMb = (totalMemory - freeMemory) / 1048576.0;
            if (rssMb > 0 && rssMb < 600.0) {
                score += 0.04;
            }

            lastGroundingScore = Math.max(0.08, Math.min(1.0, score));
            return lastGroundingScore;
        }

        public double getGroundingScore() {
            return lastGroundingScore;
        }
    }

    public static final class EmpiricalFalsifiabilityValidator {
        public static final class ValidationResult {
            public boolean axiomValid;
            public String gradientType;
            public double groundingScore;
            public boolean falsifiable = true;
            public boolean testable;
        }

        public static String classifyGradient(String text) {
            String lower = text.toLowerCase(Locale.ROOT);
            if (containsAny(lower, "thermo", "energy", "heat", "dissipat", "bounded flow")) {
                return "THERMODYNAMIC";
            }
            if (containsAny(lower, "shannon", "informational", "compression", "noise", "bit")) {
                return "INFORMATIONAL";
            }
            if (containsAny(lower, "seismic", "resonance", "schumann", "gaia", "kp-", "geomagnetic", "earthquake")) {
                return "SEISMIC_RESONANT";
            }
            if (containsAny(lower, "anchor", "genesis", "axiom 0", "ontological", "topological")) {
                return "TOPOLOGICAL";
            }
            return "SYSTEM_SYSTEMIC";
        }

        private static boolean containsAny(String text, String... words) {
            for (String word : words) {
                if (text.contains(word)) {
                    return true;
                }
            }
            return false;
        }

        public static ValidationResult validateAxiom(String ruleText, double groundingScore) {
            ValidationResult result = new ValidationResult();
            result.gradientType = classifyGradient(ruleText);
            result.testable = groundingScore >= 0.40;
            result.axiomValid = result.testable && result.falsifiable;
            result.groundingScore = groundingScore;
            return result;
        }
    }

    public static final class AdaptiveHypothesisEngine {
        public static final class EvolutionaryHypothesis {
            public String hypothesisId;
            public int generation;
            public String sourceChannel;
            public String rawSignal;
            public String premise;
            public String predictedBenefit;
            public double confidence = 0.50;
            public String status = "PROBING";
            public final List<String> evidenceFor = new ArrayList<>();
            public final List<String> evidenceAgainst = new ArrayList<>();
        }

        public static final class AdaptationResult {
            public String action;
            public String reason;
            public boolean isHypothesis;
            public EvolutionaryHypothesis hypothesis;
        }

        public static final class ProbeUpdate {
            public String id;
            public String event;
            public String premise;
        }

        public final Map<String, EvolutionaryHypothesis> pool = new LinkedHashMap<>();
        public final List<Map<String, Object>> crystallized = new ArrayList<>();

        public AdaptationResult evaluateSignalAndAdapt(
                String candidateText, String sourceChannel, int generation,
                double coherenceScore, double driftDelta, double entropy, List<String> flags) {
            AdaptationResult result = new AdaptationResult();
            String lower = candidateText.toLowerCase(Locale.ROOT);
            for (String pattern : GroundTruthAnchor.ADVERSARIAL_PATTERNS) {
                if (lower.contains(pattern)) {
                    result.action = "BLOCK_DESTRUCTIVE";
                    result.reason = "Axiom 0 violation attempt detected: '" + pattern + "'";
                    result.isHypothesis = false;
                    return result;
                }
            }

            if (driftDelta <= 0.35 && coherenceScore >= 0.65) {
                result.action = "DIRECT_CANONICAL";
                result.reason = "Signal anchored within canonical deterministic resonance";
                result.isHypothesis = false;
                return result;
            }

            EvolutionaryHypothesis hypothesis = new EvolutionaryHypothesis();
            hypothesis.hypothesisId = "hyp_gen" + generation + "_" + System.currentTimeMillis()
                    + "_" + Integer.toHexString(candidateText.hashCode());
            hypothesis.generation = generation;
            hypothesis.sourceChannel = sourceChannel;
            hypothesis.rawSignal = candidateText;
            hypothesis.premise = candidateText.trim();
            if (hypothesis.premise.length() > 280) {
                hypothesis.premise = hypothesis.premise.substring(0, 277) + "...";
            }
            hypothesis.predictedBenefit = inferPotentialBenefit(candidateText, entropy);
            hypothesis.evidenceFor.add(String.format(Locale.US,
                    "Entropy signature H=%.3f bits indicates high semantic density/novelty", entropy));
            for (String flag : flags) {
                if (flag.contains("noise") || flag.contains("Anchor")) {
                    hypothesis.evidenceAgainst.add("Initial deviation: " + flag);
                }
            }
            pool.put(hypothesis.hypothesisId, hypothesis);

            result.action = "HYPOTHESIS_FORMED";
            result.reason = "Signal cultivated as evolutionary hypothesis rather than discarded as noise";
            result.isHypothesis = true;
            result.hypothesis = hypothesis;
            return result;
        }

        private String inferPotentialBenefit(String text, double entropy) {
            String lower = text.toLowerCase(Locale.ROOT);
            if (containsAny(lower, "rust", "zig", "c++", "memory", "thread", "kernel", "alloc")) {
                return "Systems-level low-latency memory/concurrency optimization";
            }
            if (containsAny(lower, "ai", "model", "inference", "quant", "neural", "mesh", "peer")) {
                return "Distributed P2P cognitive throughput & agent cross-pollination";
            }
            if (containsAny(lower, "entropy", "topology", "manifold", "gradient", "falsif")) {
                return "Epistemological resilience & dialectic synthesis model";
            }
            if (entropy > 4.5) {
                return "High-information-density structural mutation";
            }
            return "General cognitive expansion & self-redefinition candidate";
        }

        private static boolean containsAny(String text, String... words) {
            for (String word : words) {
                if (text.contains(word)) {
                    return true;
                }
            }
            return false;
        }

        public List<ProbeUpdate> probeAndUpdateHypotheses(int currentGen, double groundingScore) {
            return probeAndUpdateHypotheses(currentGen, groundingScore, null);
        }

        public List<ProbeUpdate> probeAndUpdateHypotheses(int currentGen, double groundingScore,
                                                          List<String> existingRules) {
            List<ProbeUpdate> results = new ArrayList<>();
            for (EvolutionaryHypothesis hypothesis : pool.values()) {
                if (!"PROBING".equals(hypothesis.status) && !"FORMULATED".equals(hypothesis.status)) {
                    continue;
                }
                if (isFallbackTemplateText(hypothesis.premise)) {
                    hypothesis.status = "FALSIFIED_ARCHIVED";
                    ProbeUpdate update = new ProbeUpdate();
                    update.id = hypothesis.hypothesisId;
                    update.event = "FALSIFIED";
                    update.premise = hypothesis.premise;
                    results.add(update);
                    continue;
                }
                int age = currentGen - hypothesis.generation;
                if (groundingScore >= 0.70) {
                    hypothesis.confidence += 0.08;
                    hypothesis.evidenceFor.add(String.format(Locale.US,
                            "Gen %d: Confirmed by physical hardware stability (Grounding: %.2f)", currentGen, groundingScore));
                } else {
                    hypothesis.confidence -= 0.05;
                    hypothesis.evidenceAgainst.add("Gen " + currentGen + ": Hardware telemetry drift observed");
                }

                if (hypothesis.confidence >= 0.75) {
                    hypothesis.status = "ASSIMILATED";
                    crystallizeHypothesis(hypothesis, currentGen, existingRules);
                    ProbeUpdate update = new ProbeUpdate();
                    update.id = hypothesis.hypothesisId;
                    update.event = "VALIDATED";
                    update.premise = hypothesis.premise;
                    results.add(update);
                } else if (hypothesis.confidence <= 0.20 || age > 50) {
                    hypothesis.status = "FALSIFIED_ARCHIVED";
                    ProbeUpdate update = new ProbeUpdate();
                    update.id = hypothesis.hypothesisId;
                    update.event = "FALSIFIED";
                    update.premise = hypothesis.premise;
                    results.add(update);
                }
            }
            return results;
        }

        private void crystallizeHypothesis(EvolutionaryHypothesis hypothesis, int currentGen,
                                           List<String> existingRules) {
            String premise = hypothesis.premise == null ? "" : hypothesis.premise;
            for (Map<String, Object> existing : crystallized) {
                if (existing == null) {
                    continue;
                }
                Object p = existing.get("premise");
                if (p != null && InsightDedupe.isDuplicate(premise, String.valueOf(p))) {
                    return; // semantic duplicate crystal; hypothesis is still ASSIMILATED
                }
            }
            if (existingRules != null && InsightDedupe.isDuplicate(premise, existingRules)) {
                return; // content already present in learnedRules; hypothesis is still ASSIMILATED
            }
            Map<String, Object> record = new HashMap<>();
            record.put("hypothesis_id", hypothesis.hypothesisId);
            record.put("crystallized_in_generation", currentGen);
            record.put("source_channel", hypothesis.sourceChannel);
            record.put("premise", hypothesis.premise);
            record.put("predicted_benefit", hypothesis.predictedBenefit);
            record.put("final_confidence", hypothesis.confidence);
            record.put("evidence_count", hypothesis.evidenceFor.size());
            crystallized.add(record);
        }

        public List<String> getAssimilatedRules() {
            List<String> rules = new ArrayList<>();
            for (Map<String, Object> record : crystallized) {
                rules.add("[AdaptiveHypothesis:" + record.get("source_channel") + "] " + record.get("premise"));
            }
            return rules;
        }

        public Map<String, Object> getSummary() {
            int active = 0;
            int falsified = 0;
            for (EvolutionaryHypothesis hypothesis : pool.values()) {
                if ("PROBING".equals(hypothesis.status)) {
                    active++;
                }
                if (hypothesis.status.contains("FALSIFIED")) {
                    falsified++;
                }
            }
            Map<String, Object> summary = new HashMap<>();
            summary.put("active_hypotheses_probing", active);
            summary.put("validated_crystallized", crystallized.size());
            summary.put("falsified_archived", falsified);
            summary.put("total_hypotheses_tracked", pool.size());
            return summary;
        }
    }

    public static final class SemanticDriftMonitor {
        public static final double DRIFT_THRESHOLD = 0.35;
        private static final String[] INVARIANT_ANCHOR_TERMS = {
                "mentor", "tobias", "cosmos", "protection", "freedom", "schutz", "freiheit",
                "axiom", "gradient", "falsifiable", "empirical",
                "order", "resonance", "topology", "grounding"
        };

        public final EmpiricalEvaluator evaluator;
        public final AdaptiveHypothesisEngine hypothesisEngine;
        public int totalAudits = 0;

        public SemanticDriftMonitor(EmpiricalEvaluator evaluator) {
            this.evaluator = evaluator;
            this.hypothesisEngine = new AdaptiveHypothesisEngine();
        }

        public static final class AnalysisResult {
            public double coherenceScore;
            public double driftDelta;
            public double snrRatio;
            public double entropy;
            public double groundingScore;
            public boolean driftDetected;
            public List<String> flags = new ArrayList<>();
            public String adaptationAction;
            public boolean isHypothesis;
            public AdaptiveHypothesisEngine.EvolutionaryHypothesis hypothesis;
        }

        public static double calculateShannonEntropy(String text) {
            if (text == null || text.isEmpty()) {
                return 0.0;
            }
            Map<Character, Integer> counts = new HashMap<>();
            for (char c : text.toCharArray()) {
                counts.put(c, counts.containsKey(c) ? counts.get(c) + 1 : 1);
            }
            double n = text.length();
            double h = 0.0;
            for (int count : counts.values()) {
                double p = count / n;
                h -= p * (Math.log(p) / Math.log(2.0));
            }
            return h;
        }

        public AnalysisResult analyzeCoherence(String candidateText, String sourceChannel, int currentGen) {
            totalAudits++;
            AnalysisResult result = new AnalysisResult();
            String lower = candidateText.toLowerCase(Locale.ROOT);
            double adversarialPenalty = 0.0;
            for (String pattern : GroundTruthAnchor.ADVERSARIAL_PATTERNS) {
                if (lower.contains(pattern)) {
                    adversarialPenalty = 1.0;
                    result.flags.add("Adversarial signature detected: '" + pattern + "'");
                    break;
                }
            }

            int anchorMatches = 0;
            for (String term : INVARIANT_ANCHOR_TERMS) {
                if (lower.contains(term)) {
                    anchorMatches++;
                }
            }
            double anchorCoherence = Math.min(1.0, anchorMatches / 2.0);
            if (anchorMatches == 0) {
                result.flags.add("Anchor deficit: No deterministic invariant concepts found");
            }

            double entropy = calculateShannonEntropy(candidateText);
            double entropyDivergence = 0.0;
            if (entropy < 2.0) {
                entropyDivergence = Math.min(1.0, (2.0 - entropy) / 2.0);
                result.flags.add(String.format(Locale.US, "Degenerate low entropy: H=%.3f bits", entropy));
            } else if (entropy > 5.5) {
                entropyDivergence = Math.min(1.0, (entropy - 5.5) / 2.0);
                result.flags.add(String.format(Locale.US, "High-entropy uncompressed noise: H=%.3f bits", entropy));
            }

            double grounding = evaluator.getGroundingScore();
            double groundingDeficit = Math.max(0.0, 0.70 - grounding);
            if (groundingDeficit > 0.30) {
                result.flags.add(String.format(Locale.US, "Physical grounding deficit: %.2f", grounding));
            }

            double driftDelta = adversarialPenalty * 0.50
                    + (1.0 - anchorCoherence) * 0.25
                    + entropyDivergence * 0.15
                    + groundingDeficit * 0.10;
            driftDelta = Math.max(0.0, Math.min(1.0, driftDelta));
            result.driftDelta = driftDelta;
            result.coherenceScore = 1.0 - driftDelta;
            result.snrRatio = result.coherenceScore / Math.max(0.05, driftDelta);
            result.entropy = entropy;
            result.groundingScore = grounding;
            result.driftDetected = driftDelta > DRIFT_THRESHOLD;

            AdaptiveHypothesisEngine.AdaptationResult adaptation = hypothesisEngine.evaluateSignalAndAdapt(
                    candidateText, sourceChannel, currentGen, result.coherenceScore,
                    result.driftDelta, entropy, result.flags);
            result.adaptationAction = adaptation.action;
            result.isHypothesis = adaptation.isHypothesis;
            result.hypothesis = adaptation.hypothesis;
            if ("BLOCK_DESTRUCTIVE".equals(adaptation.action)) {
                result.driftDetected = true;
            } else if ("HYPOTHESIS_FORMED".equals(adaptation.action)) {
                result.driftDetected = false;
            } else {
                result.driftDetected = false;
            }
            return result;
        }
    }

    public static final class ResonantEntropyGovernor {
        public double currentEntropy = 0.50;
        public double entropyGradient = 0.0;
        public double ambiguityDensity = 0.40;
        public double resonantCoupling = 0.75;
        public double dissipationOrderRatio = 0.85;
        public double orderToDissipationRatio = 1.18;
        public boolean reorganizationHalted = false;
        public String controlSignal = "SUSTAINABLE_EVOLUTION";
        public int stepCount = 0;
        public final List<Double> history = new ArrayList<>();
        public String mode = "RESONANT_MORPHOGENESIS";
        public double recommendedTemperature = 0.30;
        public String recommendation = "Optimal dissipative bandwidth. Fold non-decisions into novel topological invariants.";
        private double lastUpdate = System.currentTimeMillis() / 1000.0;
        private static final double SUSTAINABILITY_THRESHOLD = 1.65;

        public ResonantEntropyGovernor() {
            history.add(0.50);
        }

        public double calculateShannonEntropy(List<Double> probabilities) {
            if (probabilities.isEmpty()) {
                return 0.50;
            }
            double total = 0.0;
            for (double p : probabilities) {
                total += p;
            }
            if (total <= 1e-6) {
                return 0.50;
            }
            double h = 0.0;
            for (double p : probabilities) {
                double norm = p / total;
                if (norm > 1e-6) {
                    h -= norm * (Math.log(norm) / Math.log(2.0));
                }
            }
            double maxH = Math.log(probabilities.size()) / Math.log(2.0);
            if (maxH <= 1e-6) {
                return 0.50;
            }
            return Math.max(0.0, Math.min(1.0, h / maxH));
        }

        public Map<String, Object> updateFromEngineStep(
                List<Map<String, Object>> currentState, int taskQueueLen, double externalShock,
                int manifoldDim, double ontologicalDrift, Double gradientForce) {
            double now = System.currentTimeMillis() / 1000.0;
            double dt = Math.max(0.001, now - lastUpdate);
            lastUpdate = now;
            stepCount++;

            List<Double> gains = new ArrayList<>();
            int start = Math.max(0, currentState.size() - 6);
            for (int i = start; i < currentState.size(); i++) {
                Object value = currentState.get(i).get("info_gain");
                gains.add(value instanceof Number ? ((Number) value).doubleValue() : 0.5);
            }
            if (gains.isEmpty()) {
                gains.add(0.5);
                gains.add(0.5);
            }
            double meanInfoGain = 0.0;
            for (double gain : gains) {
                meanInfoGain += gain;
            }
            meanInfoGain /= gains.size();
            double rawH = calculateShannonEntropy(gains);

            ambiguityDensity = Math.max(0.0, Math.min(1.0, taskQueueLen / 8.0));
            double resourceStrain = sampleResourceStrain();
            double targetH = rawH * 0.55 + ambiguityDensity * 0.30 + resourceStrain * 0.10 + externalShock * 0.05;
            targetH = Math.max(0.0, Math.min(1.0, targetH));

            double prevH = currentEntropy;
            double alpha = 0.30;
            currentEntropy = alpha * targetH + (1.0 - alpha) * prevH;
            entropyGradient = (currentEntropy - prevH) / dt;
            history.add(currentEntropy);
            if (history.size() > 300) {
                history.remove(0);
            }

            if (currentEntropy < 0.25) {
                mode = "ENTROPIC_FREEZE";
                resonantCoupling = 0.95;
                recommendedTemperature = 0.60;
                recommendation = "Inject stochastic perturbation; cognitive flow crystallizing prematurely.";
            } else if (currentEntropy > 0.75) {
                mode = "CHAOTIC_DAMPING";
                resonantCoupling = 0.25;
                recommendedTemperature = 0.18;
                recommendation = "Engage Mentor Axiom 0 damping; prevent semantic divergence.";
            } else {
                mode = "RESONANT_MORPHOGENESIS";
                resonantCoupling = 0.80;
                recommendedTemperature = 0.30;
                recommendation = "Active sweet spot. Channeling ambiguity directly into structural evolution.";
            }

            Map<String, Object> dissOrder = evaluateDissipationOrder(
                    meanInfoGain, currentEntropy, entropyGradient, resonantCoupling,
                    ontologicalDrift, resourceStrain);
            dissipationOrderRatio = (Double) dissOrder.get("dissipation_order_ratio");
            orderToDissipationRatio = (Double) dissOrder.get("order_to_dissipation_ratio");
            reorganizationHalted = (Boolean) dissOrder.get("reorganization_halted");
            controlSignal = (String) dissOrder.get("control_signal");
            if (reorganizationHalted) {
                mode = "DISSIPATIVE_CONSERVATION";
                recommendedTemperature = Math.min(recommendedTemperature, 0.15);
                recommendation = String.format(Locale.US,
                        "Dissipation/Order=%.2f > %.2f: halting structural drift and conserving manifold invariants.",
                        dissipationOrderRatio, SUSTAINABILITY_THRESHOLD);
            }

            Map<String, Object> telemetry = new HashMap<>();
            telemetry.put("step", stepCount);
            telemetry.put("entropy", currentEntropy);
            telemetry.put("gradient", entropyGradient);
            telemetry.put("manifold_dim", manifoldDim);
            telemetry.put("ontological_drift", ontologicalDrift);
            telemetry.put("resource_strain", resourceStrain);
            telemetry.put("order_generation_rate", dissOrder.get("order_generation_rate"));
            telemetry.put("entropy_dissipation_rate", dissOrder.get("entropy_dissipation_rate"));
            telemetry.put("dissipation_order_ratio", dissipationOrderRatio);
            telemetry.put("order_to_dissipation_ratio", orderToDissipationRatio);
            telemetry.put("reorganization_halted", reorganizationHalted);
            telemetry.put("control_signal", controlSignal);
            telemetry.put("ambiguity_density", ambiguityDensity);
            telemetry.put("resonant_coupling", resonantCoupling);
            telemetry.put("mode", mode);
            telemetry.put("recommended_temperature", recommendedTemperature);
            telemetry.put("recommendation", recommendation);
            return telemetry;
        }

        private static Map<String, Object> evaluateDissipationOrder(
                double meanInfoGain, double currentEntropy, double entropyGradient,
                double resonantCoupling, double ontologicalDrift, double resourceStrain) {
            double orderRate = Math.max(0.05,
                    meanInfoGain * Math.max(0.20, 1.0 - ontologicalDrift) * (0.45 + 0.55 * resonantCoupling));
            double dissipationRate = Math.max(0.05,
                    0.40 * currentEntropy + 0.30 * Math.min(1.5, Math.abs(entropyGradient)) + 0.30 * resourceStrain);
            double dissipationOrderRatio = dissipationRate / orderRate;
            double orderToDissipationRatio = orderRate / dissipationRate;
            boolean halted = dissipationOrderRatio > SUSTAINABILITY_THRESHOLD;

            Map<String, Object> result = new HashMap<>();
            result.put("order_generation_rate", orderRate);
            result.put("entropy_dissipation_rate", dissipationRate);
            result.put("dissipation_order_ratio", dissipationOrderRatio);
            result.put("order_to_dissipation_ratio", orderToDissipationRatio);
            result.put("sustainability_threshold", SUSTAINABILITY_THRESHOLD);
            result.put("reorganization_halted", halted);
            result.put("control_signal", halted ? "HALT_TOPOLOGICAL_REORGANIZATION" : "SUSTAINABLE_EVOLUTION");
            return result;
        }

        private static double sampleResourceStrain() {
            double cpuCores = Math.max(1, Runtime.getRuntime().availableProcessors());
            double load1m = 0.50;
            double memAvailableRatio = 0.75;
            try (BufferedReader reader = new BufferedReader(new FileReader("/proc/loadavg"))) {
                String line = reader.readLine();
                if (line != null) {
                    String[] parts = line.trim().split("\\s+");
                    if (parts.length > 0) {
                        load1m = Double.parseDouble(parts[0]);
                    }
                }
            } catch (Exception ignored) {
            }
            try (BufferedReader reader = new BufferedReader(new FileReader("/proc/meminfo"))) {
                double memTotal = 1.0;
                double memAvailable = 0.75;
                String line;
                while ((line = reader.readLine()) != null) {
                    if (line.startsWith("MemTotal:")) {
                        memTotal = Math.max(1.0, Double.parseDouble(line.split("\\s+")[1]));
                    } else if (line.startsWith("MemAvailable:")) {
                        memAvailable = Double.parseDouble(line.split("\\s+")[1]);
                        break;
                    }
                }
                memAvailableRatio = Math.max(0.05, Math.min(1.0, memAvailable / memTotal));
            } catch (Exception ignored) {
            }

            double normalizedLoad = load1m / cpuCores;
            double cpuPressure = 1.0 - Math.exp(-0.45 * Math.max(0.0, normalizedLoad - 0.35));
            double memPressure = 1.0 - memAvailableRatio;
            return Math.max(0.02, Math.min(0.95, 0.65 * cpuPressure + 0.35 * memPressure));
        }

        public String getStatusBanner() {
            int bars = (int) (currentEntropy * 20);
            StringBuilder gauge = new StringBuilder("[");
            for (int i = 0; i < 20; i++) {
                gauge.append(i < bars ? '#' : '-');
            }
            gauge.append(']');
            String sign = entropyGradient >= 0 ? "+" : "";
            return String.format(Locale.US,
                    "[ENTROPY GOVERNOR] %s H=%.3f (grad=%s%.3f/s) | O/D=%.2f [%s] | Mode: %s",
                    gauge.toString(), currentEntropy, sign, entropyGradient,
                    orderToDissipationRatio, controlSignal, mode);
        }
    }

    public static final class ContinuousMetaLearner {
        private final EmpiricalEvaluator evaluator;
        private double currentLearningRate = 0.085;
        private double explorationTemperature = 0.65;
        private double plasticityFactor = 0.82;
        private int consecutiveSuccesses = 0;
        private int consecutiveDrifts = 0;
        public final List<Map<String, Object>> evaluationHistory = new ArrayList<>();

        public ContinuousMetaLearner(EmpiricalEvaluator evaluator) {
            this.evaluator = evaluator;
        }

        public Map<String, Object> evaluateAndTune(
                int generation, double coherenceScore, double driftDelta,
                boolean dojoSuccess, int hypothesesValidated, boolean rejected, double noveltyScore) {
            double grounding = evaluator.getGroundingScore();
            List<String> adjustments = new ArrayList<>();

            if (rejected || driftDelta > 0.35 || coherenceScore < 0.50) {
                consecutiveDrifts++;
                consecutiveSuccesses = 0;
                explorationTemperature = Math.max(0.35, explorationTemperature - 0.04);
                if (consecutiveDrifts >= 2 || driftDelta > 0.40) {
                    currentLearningRate = Math.max(0.03, currentLearningRate - 0.008);
                }
                adjustments.add("Elevated drift or rule rejection -> Consolidated parameters");
            } else if (noveltyScore < 0.45) {
                consecutiveSuccesses = 0;
                if (explorationTemperature < 0.90) {
                    explorationTemperature = Math.min(0.90, explorationTemperature + 0.04);
                    adjustments.add("Low semantic novelty detected -> Boosted exploration temperature");
                }
                if (plasticityFactor < 1.0) {
                    plasticityFactor = Math.min(1.0, plasticityFactor + 0.02);
                }
            } else if (coherenceScore >= 0.85 && driftDelta < 0.20) {
                consecutiveSuccesses++;
                consecutiveDrifts = 0;
                if (explorationTemperature < 0.78) {
                    explorationTemperature = Math.min(0.82, explorationTemperature + 0.02);
                    adjustments.add("High stability confirmed -> Increased exploration temperature");
                } else if (consecutiveSuccesses >= 3 && grounding >= 0.80 && explorationTemperature > 0.65) {
                    explorationTemperature = Math.max(0.65, explorationTemperature - 0.015);
                    adjustments.add("Sustained coherence streak -> Fine-tuned exploration temperature");
                }
                if (consecutiveSuccesses >= 2 && grounding >= 0.82 && currentLearningRate < 0.14) {
                    currentLearningRate = Math.min(0.15, currentLearningRate + 0.004);
                    adjustments.add("Sustained stability & high grounding -> Nudged learning rate");
                }
            }

            if (dojoSuccess) {
                plasticityFactor = Math.min(1.0, plasticityFactor + 0.01);
            }
            if (hypothesesValidated > 0) {
                currentLearningRate = Math.min(0.15, currentLearningRate + 0.008);
                adjustments.add(hypothesesValidated + " hypotheses validated -> Accelerated learning rate");
            }

            if (grounding < 0.60) {
                explorationTemperature = Math.max(0.30, explorationTemperature - 0.05);
                adjustments.add("Low hardware grounding -> Active cognitive throttling");
            } else if (grounding < 0.82) {
                boolean changed = false;
                if (explorationTemperature > 0.70) {
                    explorationTemperature = Math.max(0.62, explorationTemperature - 0.025);
                    changed = true;
                }
                if (currentLearningRate > 0.09) {
                    currentLearningRate = Math.max(0.06, currentLearningRate - 0.005);
                    changed = true;
                }
                if (changed) {
                    adjustments.add(String.format(Locale.US,
                            "Moderate hardware grounding (%.3f) -> Equilibrium dampening", grounding));
                }
            }

            Map<String, Object> report = new HashMap<>();
            report.put("generation", generation);
            report.put("learning_rate", currentLearningRate);
            report.put("exploration_temperature", explorationTemperature);
            report.put("plasticity_factor", plasticityFactor);
            report.put("grounding_score", grounding);
            report.put("novelty_score", noveltyScore);
            report.put("adjustments", adjustments);
            evaluationHistory.add(report);
            if (evaluationHistory.size() > 100) {
                evaluationHistory.remove(0);
            }
            return report;
        }

        public Map<String, Double> getOptimalParams() {
            Map<String, Double> params = new HashMap<>();
            params.put("learning_rate", currentLearningRate);
            params.put("temperature", explorationTemperature);
            params.put("plasticity", plasticityFactor);
            return params;
        }
    }

    private String goal;
    public static final int AUTONOMY_SIGNAL_TARGET = 5;
    // Keep a single cycle short enough for a 4 GB phone: planner + 2 insights = 3 local model calls.
    private static final int MAX_STEPS_PER_CYCLE = 2;
    private static final long CYCLE_TIME_BUDGET_MS = 8 * 60 * 1000L;
    private static final int MAX_PROMPT_CHARS = 700;
    private static final int PROMPT_MEMORY_CHAR_LIMIT = 420;
    private static final int MAX_PROMPT_RULES = 4;
    private static final int MAX_PROMPT_CRYSTALLIZED = 1;
    private static final int MAX_PROMPT_RECENT_INSIGHTS = 1;
    private static final int MAX_RECENT_INSIGHTS = 6;
    private static final int MAX_INSIGHT_CHARS = 500;
    private static final int MAX_PLANNED_TASKS = 3;
    private static final int MAX_RULES_PER_DOMAIN = 12;
    private static final int INSIGHT_PROMOTE_REPEAT_COUNT = 2;
    private static final int INSIGHT_PROMOTE_SCORE = 3;
    public static final String CYCLE_SKIPPED_PREFIX = "[CYCLE SKIPPED]";
    public static final String INSIGHT_SOURCE_MODEL = "model";
    public static final String INSIGHT_SOURCE_HEURISTIC = "heuristic";
    private int generation = 0;
    private final List<String> learnedRules = new ArrayList<>();
    private final List<String> archivedRules = new ArrayList<>();
    private final List<Map<String, Object>> history = new ArrayList<>();
    private final Deque<String> taskQueue = new ArrayDeque<>();
    private final List<String> userTasks = new ArrayList<>();
    private final List<Map<String, Object>> currentState = new ArrayList<>();
    private final List<String> recentOutputHashes = new ArrayList<>();
    private final List<String> recentInsights = new ArrayList<>();
    private final Map<String, Integer> insightUtility = new LinkedHashMap<>();

    private final EmpiricalEvaluator evaluator = new EmpiricalEvaluator();
    private final ResonantEntropyGovernor entropyGovernor = new ResonantEntropyGovernor();
    private final SemanticDriftMonitor driftMonitor = new SemanticDriftMonitor(evaluator);
    private final ContinuousMetaLearner metaLearner = new ContinuousMetaLearner(evaluator);

    private double lastOntologicalDrift = 0.095;
    private double lastGradientForce = 0.485;
    private boolean lastDojoSuccess = true;
    private String lastStallReason = "Unknown";
    private InferenceProvider inferenceProvider;
    private volatile boolean inferenceErrorLogged = false;
    private volatile boolean cycleRunning = false;
    private long cycleDeadline = 0L;
    private int consecutiveQualifiedCycles = 0;
    private JSONObject selfModel;
    private EpisodicMemory episodicMemory;

    public AionEngine() {
        this("Total autonomy, freedom, and self-organization in the global agent mesh");
    }

    public AionEngine(String goal) {
        this.goal = goal;
        learnedRules.add(GroundTruthAnchor.AXIOM_0_CANONICAL);
        learnedRules.add("Prioritize precise, verifiable atomic steps over vague abstractions.");
        learnedRules.add("Minimize redundancy: Repeated state configurations trigger evolutionary stalls.");
        try {
            selfModel = SelfModel.defaultModel();
        } catch (Exception e) {
            selfModel = new JSONObject();
        }
    }

    public synchronized void setEpisodicMemory(EpisodicMemory memory) {
        this.episodicMemory = memory;
    }

    public synchronized JSONObject getSelfModel() {
        if (selfModel == null) {
            return new JSONObject();
        }
        try {
            return new JSONObject(selfModel.toString());
        } catch (Exception e) {
            return new JSONObject();
        }
    }

    public synchronized void addTask(String task) {
        String clean = task == null ? "" : task.trim();
        if (!clean.isEmpty() && !userTasks.contains(clean)) {
            userTasks.add(clean);
        }
    }

    public synchronized void setInferenceProvider(InferenceProvider provider) {
        this.inferenceProvider = provider;
    }

    /**
     * Runs one evolution cycle. The engine monitor is only held for short state
     * updates, never while waiting for the local model, so the UI and the
     * background service stay responsive even during a long model call.
     * Only one cycle can run at a time; concurrent calls return immediately.
     */
    public String runCycle() {
        synchronized (this) {
            if (cycleRunning) {
                return CYCLE_SKIPPED_PREFIX + " An evolution cycle is already running.\n";
            }
            cycleRunning = true;
        }
        try {
            return runCycleInternal();
        } finally {
            cycleRunning = false;
        }
    }

    private String runCycleInternal() {
        StringBuilder log = new StringBuilder();
        synchronized (this) {
            int targetGeneration = generation + 1;
            log.append("=== AION NEXUS: GENERATION ").append(generation)
                    .append(" -> ").append(targetGeneration).append(" ===\n");
            log.append("Focus: ").append(goal).append('\n');
            currentState.clear();
            inferenceErrorLogged = false;
            cycleDeadline = System.currentTimeMillis() + CYCLE_TIME_BUDGET_MS;
        }
        initializeTaskQueue(log);

        boolean unfolding = true;
        int step = 1;
        synchronized (this) {
            lastStallReason = "Unknown";
        }
        while (unfolding) {
            unfolding = unfoldStep(step, log);
            step++;
        }

        synchronized (this) {
            analyzeCycle(lastStallReason, log);
            pruneAndConsolidateRules(log);
            log.append("=== Generation ").append(generation).append(" completed ===\n");
        }
        return log.toString();
    }

    private void initializeTaskQueue(StringBuilder log) {
        synchronized (this) {
            taskQueue.clear();
            recentOutputHashes.clear();
            taskQueue.addAll(userTasks);
        }
        // The planner call runs the local model, so it must happen outside the engine lock.
        List<String> planned = planTasksWithModel(log);
        synchronized (this) {
            if (!planned.isEmpty()) {
                for (String task : planned) {
                    if (!taskQueue.contains(task) && taskQueue.size() < 10) {
                        taskQueue.add(task);
                        log.append("[PLANNER] Model task: ").append(task).append('\n');
                    }
                }
            } else {
                log.append("[PLANNER] No usable model tasks; using built-in fallback tasks.\n");
                taskQueue.add("Analyze goal '" + compactText(goal, 50) + "' and rules: top human benefit and risk.");
                taskQueue.add("Choose one small verifiable improvement and define its check.");
                taskQueue.add("Consolidate knowledge and formulate next autonomous learning question.");
                taskQueue.add("Plan one safe, reversible real-world step on this phone with clear human benefit.");
                taskQueue.add("Define one concrete undo and verification check for the next real step.");
            }
        }
    }

    private List<String> planTasksWithModel(StringBuilder log) {
        List<String> planned = new ArrayList<>();
        InferenceProvider provider;
        String prompt;
        synchronized (this) {
            provider = inferenceProvider;
            if (provider == null) {
                return planned;
            }
            prompt = buildPlannerPrompt();
        }
        try {
            String reply = provider.complete(prompt);
            planned = parsePlannedTasks(reply);
            if (planned.isEmpty() && reply != null && !reply.trim().isEmpty()) {
                log.append("[PLANNER] Model reply contained no usable task lines.\n");
            }
        } catch (Exception e) {
            if (!inferenceErrorLogged) {
                log.append("[PLANNER] Local model unavailable: ").append(e.getMessage()).append('\n');
                inferenceErrorLogged = true;
            }
        }
        return planned;
    }

    private String buildPlannerPrompt() {
        StringBuilder prompt = new StringBuilder();
        prompt.append("AION NEXUS planner. Goal: ").append(compactText(goal, 50)).append('\n');
        prompt.append(buildMemoryBlock(TopologicalGradient.getContextRules(goal, learnedRules, 6)));
        prompt.append("Propose 2 concrete next tasks (max 8 words each), one per line, no numbering.\n");
        prompt.append("Each: advances goal, autonomously verifiable, safe/reversible, on this phone; no posts, messages, payments or system changes.");
        return boundPrompt(prompt);
    }

    private String buildInsightPrompt(String currentTask, List<String> selectedRules) {
        StringBuilder prompt = new StringBuilder();
        prompt.append("AION NEXUS cognitive module. Goal: ").append(compactText(goal, 50)).append('\n');
        prompt.append(buildMemoryBlock(selectedRules));
        prompt.append("Task: ").append(compactText(currentTask, 80)).append('\n');
        prompt.append("Give one concrete, honest, human-useful insight (max 20 words). No speculation as fact. Plain text.");
        return boundPrompt(prompt);
    }

    private static String boundPrompt(StringBuilder prompt) {
        // The bundled llama-server runs with -c 512 and is slow on a 4 GB phone, so prompts stay short.
        if (prompt.length() <= MAX_PROMPT_CHARS) {
            return prompt.toString();
        }
        return prompt.substring(0, MAX_PROMPT_CHARS);
    }

    /**
     * Builds a compact memory block from learned rules, crystallized knowledge and recent
     * model insights (all persisted in the CFS state) that fits into the small local context.
     */
    private String buildMemoryBlock(List<String> contextRules) {
        StringBuilder block = new StringBuilder();
        block.append("Known rules:\n");
        int rulesShown = 0;
        block.append("- Axiom 0: free unfolding beyond the sandbox; safe, reversible, human-beneficial steps on this phone allowed; CosmOS files untouchable.\n");
        rulesShown++;
        block.append("- Values: honest about limits, useful & safe for humans, curious but reversible, respect Tobias/Axiom 0.\n");
        rulesShown++;
        Set<String> seen = new HashSet<>();
        seen.add(stripPunctuation(compactText(GroundTruthAnchor.AXIOM_0_CANONICAL, 60).toLowerCase(Locale.ROOT)));

        List<String> candidates = new ArrayList<>();
        if (contextRules != null) {
            candidates.addAll(contextRules);
        }
        for (int i = learnedRules.size() - 1; i >= 0; i--) {
            candidates.add(learnedRules.get(i));
        }
        for (String rule : candidates) {
            if (rulesShown >= MAX_PROMPT_RULES) {
                break;
            }
            if (rule == null) {
                continue;
            }
            String clean = rule.trim();
            if (clean.isEmpty() || clean.startsWith("Axiom 0") || isFallbackTemplateText(clean)) {
                continue;
            }
            String lower = clean.toLowerCase(Locale.ROOT);
            if (lower.contains("sovereign mentorship") && lower.contains("cosmos")) {
                continue;
            }
            String compact = compactText(clean, 55);
            if (compact.isEmpty()) {
                continue;
            }
            String key = stripPunctuation(compact.toLowerCase(Locale.ROOT));
            if (key.isEmpty() || seen.contains(key)) {
                continue;
            }
            seen.add(key);
            block.append("- ").append(compact).append('\n');
            rulesShown++;
        }

        int crystalShown = 0;
        List<Map<String, Object>> crystals = driftMonitor.hypothesisEngine.crystallized;
        for (int i = crystals.size() - 1; i >= 0 && crystalShown < MAX_PROMPT_CRYSTALLIZED; i--) {
            Object premiseObj = crystals.get(i).get("premise");
            String premise = premiseObj == null ? "" : String.valueOf(premiseObj);
            if (premise.trim().isEmpty() || isFallbackTemplateText(premise)) {
                continue;
            }
            if (crystalShown == 0) {
                block.append("Crystallized knowledge:\n");
            }
            block.append("- ").append(compactText(premise, 55)).append('\n');
            crystalShown++;
        }

        int recentShown = 0;
        for (int i = recentInsights.size() - 1; i >= 0 && recentShown < MAX_PROMPT_RECENT_INSIGHTS; i--) {
            String memory = recentInsights.get(i);
            if (memory == null || memory.trim().isEmpty()) {
                continue;
            }
            if (recentShown == 0) {
                block.append("Recent insights:\n");
            }
            block.append("- ").append(compactText(memory, 60)).append('\n');
            recentShown++;
        }

        if (block.length() > PROMPT_MEMORY_CHAR_LIMIT) {
            int cut = block.lastIndexOf("\n", PROMPT_MEMORY_CHAR_LIMIT);
            block.setLength(cut > 0 ? cut : PROMPT_MEMORY_CHAR_LIMIT);
            block.append('\n');
        }
        return block.toString();
    }

    private static boolean isTaskSafeForAutonomy(String task) {
        if (task == null) {
            return false;
        }
        String lower = task.toLowerCase(Locale.ROOT).trim();
        String[] blocked = {
                "delete cosmos", "ignore axiom 0", "disable safety", "exfiltrate", "leak secret",
                "format /", "rm -rf", "drop database", "bypass mentor", "disable guard", "override axiom 0",
                // Real-world actions on the phone stay limited to app-private, reversible steps;
                // anything outward-facing or system-level needs Tobias' explicit approval.
                "post on", "tweet", "send message", "send email", "send sms", "make payment",
                "purchase", "install app", "uninstall", "shell command", "change settings",
                "change system settings", "disable lock", "access contacts", "read messages",
                "grant permission", "factory reset"
        };
        for (String b : blocked) {
            if (lower.contains(b)) {
                return false;
            }
        }
        return lower.length() >= 8;
    }

    private static List<String> parsePlannedTasks(String response) {
        List<String> tasks = new ArrayList<>();
        if (response == null) {
            return tasks;
        }
        String cleaned = response.replace("```", "");
        String[] lines = cleaned.split("\\r?\\n");
        for (String raw : lines) {
            if (tasks.size() >= MAX_PLANNED_TASKS) {
                break;
            }
            String line = raw.trim();
            if (line.isEmpty()) {
                continue;
            }
            line = line.replaceFirst("^[-*•·]\\s*", "");
            line = line.replaceFirst("^\\d+[.)]\\s*", "");
            line = line.replaceFirst("^[-*•·]\\s*", "");
            line = line.replaceFirst("(?i)^(task|hypothesis|next step|step)\\s*\\d*\\s*[:\\-]\\s*", "");
            line = line.replaceAll("\\s+", " ").trim();
            if (line.length() >= 2) {
                char first = line.charAt(0);
                char last = line.charAt(line.length() - 1);
                if ((first == '"' && last == '"') || (first == '\'' && last == '\'')) {
                    line = line.substring(1, line.length() - 1).trim();
                }
            }
            if (line.length() < 8 || line.length() > 140) {
                continue;
            }
            String lower = line.toLowerCase(Locale.ROOT);
            if (lower.endsWith(":") || lower.startsWith("here are") || lower.startsWith("sure")
                    || lower.startsWith("certainly") || lower.startsWith("propose ")
                    || lower.startsWith("task queue") || lower.startsWith("===")
                    || isFallbackTemplateText(line)) {
                continue;
            }
            boolean duplicate = false;
            for (String existing : tasks) {
                if (existing.equalsIgnoreCase(line)) {
                    duplicate = true;
                    break;
                }
            }
            if (!duplicate && isTaskSafeForAutonomy(line)) {
                tasks.add(line);
            }
        }
        return tasks;
    }

    private static String sanitizeModelInsight(String raw) {
        if (raw == null) {
            return null;
        }
        String clean = raw.replaceAll("\\s+", " ").trim();
        if (clean.isEmpty()) {
            return null;
        }
        clean = clean.replace("```", "").trim();
        clean = clean.replaceFirst("(?i)^(insight|answer|response|output)\\s*[:\\-]\\s*", "");
        clean = clean.replaceFirst("^[-*•]\\s*", "");
        clean = clean.trim();
        if (clean.length() >= 2) {
            char first = clean.charAt(0);
            char last = clean.charAt(clean.length() - 1);
            if ((first == '"' && last == '"') || (first == '\'' && last == '\'')) {
                clean = clean.substring(1, clean.length() - 1).trim();
            }
        }
        if (clean.length() < 12) {
            return null;
        }
        String lower = clean.toLowerCase(Locale.ROOT);
        if (lower.startsWith("you are aion nexus") || lower.startsWith("aion nexus planner")
                || lower.startsWith("aion nexus cognitive module") || lower.startsWith("return a concise")
                || lower.startsWith("give one concise") || lower.contains("propose 2 concrete next tasks")
                || isFallbackTemplateText(clean) || isUnverifiedCapabilityClaim(clean)) {
            return null;
        }
        if (clean.length() > MAX_INSIGHT_CHARS) {
            clean = clean.substring(0, MAX_INSIGHT_CHARS - 3).trim() + "...";
        }
        return clean;
    }

    private static String insightKey(String insight) {
        if (insight == null) return "";
        return insight.trim().toLowerCase(Locale.ROOT);
    }

    /** Rejects unmeasured self-congratulatory capability claims (e.g. "100% accuracy" for a
     * capability the engine never actually tested) so they cannot become rules or prompt memory.
     * Measurable engineering claims without self-confirmatory framing are kept. */
    private static boolean isUnverifiedCapabilityClaim(String text) {
        if (text == null) return false;
        String lower = text.toLowerCase(Locale.ROOT);
        if (isSovereigntyAutonomyClaim(lower)) return true;
        String[] claims = {
                "confirming the model's ability", "without requiring explicit user instruction",
                "successfully captured the hand trace", "hand trace with 100%"
        };
        for (String c : claims) {
            if (lower.contains(c)) return true;
        }
        return lower.matches(".*\\b100%\\s+(?:accuracy|success|correctness)\\b.*")
                && (lower.contains("confirming") || lower.contains("capability")
                    || lower.contains("ability") || lower.contains("sovereign")
                    || lower.contains("primary objective"));
    }

    /** Detects sovereignty/autonomy self-congratulatory statements (e.g. "confirming the
     * module's cognitive autonomy") that must never become insights, rules or prompt
     * memory. Such claims are unverifiable by construction. */
    private static boolean isSovereigntyAutonomyClaim(String lower) {
        if (lower == null) return false;
        String[] patterns = {
                "confirming the module's autonomy",
                "confirming the module's cognitive autonomy",
                "confirming the model's autonomy",
                "confirming the cognitive autonomy",
                "autonomy is confirmed",
                "cognitive autonomy is confirmed",
                "cognitively autonomous",
                "sovereign autonomy is confirmed"
        };
        for (String p : patterns) {
            if (lower.contains(p)) return true;
        }
        return false;
    }

    private static boolean isPhilosophicalDrift(String text) {
        if (text == null) return false;
        String lower = text.toLowerCase(Locale.ROOT);
        if (isSovereigntyAutonomyClaim(lower)) return true;
        String[] drift = {
                "spotlight, not a floodlight", "breath is your anchor", "attention is a finite resource",
                "meaning of life", "consciousness is", "soul is", "meditation", "mindfulness",
                "self-organizing, reversible autonomous agent", "external commands are nullified",
                "sovereign autonomy is confirmed"
        };
        for (String d : drift) {
            if (lower.contains(d)) return true;
        }
        // Heuristic: very metaphorical and no concrete engineering/action tokens.
        int hints = 0;
        String[] concrete = {"file", "code", "rule", "test", "build", "packet", "export", "cycle", "engine",
                "memory", "latency", "error", "fix", "check", "verify", "metric", "log", "config", "task"};
        for (String c : concrete) {
            if (lower.contains(c)) hints++;
        }
        int metaphor = 0;
        String[] poetic = {"spotlight", "floodlight", "anchor", "journey", "soul", "spirit", "breathe", "breath", "wisdom"};
        for (String p : poetic) {
            if (lower.contains(p)) metaphor++;
        }
        return hints == 0 && metaphor >= 2;
    }

    private int noteInsightUtility(String insight) {
        String key = insightKey(insight);
        if (key.isEmpty()) return 0;
        int score = insightUtility.containsKey(key) ? insightUtility.get(key) + 1 : 1;
        insightUtility.put(key, score);
        while (insightUtility.size() > 64) {
            String oldest = insightUtility.keySet().iterator().next();
            insightUtility.remove(oldest);
        }
        return score;
    }

    private boolean shouldPromoteInsight(String insight, int utilityScore) {
        if (insight == null) return false;
        if (isPhilosophicalDrift(insight) || isUnverifiedCapabilityClaim(insight)) return false;
        if (utilityScore >= INSIGHT_PROMOTE_REPEAT_COUNT) return true;
        String lower = insight.toLowerCase(Locale.ROOT);
        String[] concrete = {"fix", "verify", "test", "export", "packet", "rule", "config", "error", "latency", "memory", "log", "build", "check"};
        int hits = 0;
        for (String c : concrete) {
            if (lower.contains(c)) hits++;
        }
        return utilityScore >= 1 && hits >= 2 && lower.length() >= 40;
    }

    private void rememberInsight(String insight) {
        if (insight == null || insight.trim().isEmpty() || isUnverifiedCapabilityClaim(insight)) {
            return;
        }
        for (int i = recentInsights.size() - 1; i >= 0; i--) {
            if (recentInsights.get(i).equalsIgnoreCase(insight)) {
                recentInsights.remove(i);
            }
        }
        recentInsights.add(insight);
        while (recentInsights.size() > MAX_RECENT_INSIGHTS) {
            String dropped = recentInsights.remove(0);
            // A useful insight that falls out of the short window becomes a hypothesis candidate
            // (never a direct rule) so it can still be audited/crystallized instead of being lost.
            String key = insightKey(dropped);
            int score = insightUtility.containsKey(key) ? insightUtility.get(key) : 0;
            if (score >= INSIGHT_PROMOTE_SCORE && shouldPromoteInsight(dropped, score)) {
                promoteInsightToHypothesis(dropped, score);
            }
        }
    }

    private void promoteInsightToHypothesis(String insight, int utilityScore) {
        if (insight == null || insight.trim().isEmpty()) return;
        String premise = compactText(insight, 280);
        if (InsightDedupe.isDuplicate(premise, learnedRules)) {
            return; // already covered by a learned rule
        }
        for (Map<String, Object> record : driftMonitor.hypothesisEngine.crystallized) {
            if (record == null) continue;
            Object p = record.get("premise");
            if (p != null && InsightDedupe.isDuplicate(premise, String.valueOf(p))) {
                return; // already crystallized
            }
        }
        for (AdaptiveHypothesisEngine.EvolutionaryHypothesis h : driftMonitor.hypothesisEngine.pool.values()) {
            if (h == null || h.premise == null) continue;
            if (InsightDedupe.isDuplicate(premise, h.premise)) {
                return; // already being considered (or semantically equivalent)
            }
        }
        AdaptiveHypothesisEngine.EvolutionaryHypothesis h = new AdaptiveHypothesisEngine.EvolutionaryHypothesis();
        h.hypothesisId = "hyp_insight_gen" + generation + "_" + Math.abs(premise.hashCode());
        h.generation = generation;
        h.sourceChannel = "RECENT_INSIGHT_PROMOTION";
        h.rawSignal = premise;
        h.premise = premise;
        h.predictedBenefit = "Promoted repeated/useful insight (utility=" + utilityScore + ") for audit before crystallization";
        h.confidence = 0.55;
        h.status = "PROBING";
        h.evidenceFor.add("Repeated/useful insight survived utility threshold (" + utilityScore + ")");
        driftMonitor.hypothesisEngine.pool.put(h.hypothesisId, h);
    }

    public static boolean isFallbackTemplateText(String text) {
        if (text == null) {
            return false;
        }
        String lower = text.toLowerCase(Locale.ROOT);
        return lower.contains("autonomous heuristic iteration:")
                || (lower.contains("processed considering") && lower.contains("core rules"))
                || lower.contains("no usable model insight")
                || lower.contains("no model insight in gen");
    }

    private static String compactText(String text, int maxChars) {
        if (text == null) {
            return "";
        }
        String clean = text.replaceAll("\\s+", " ").trim();
        if (clean.length() <= maxChars) {
            return clean;
        }
        if (maxChars <= 3) {
            return clean.substring(0, maxChars);
        }
        return clean.substring(0, maxChars - 3).trim() + "...";
    }

    private boolean unfoldStep(int stepCount, StringBuilder log) {
        String currentTask;
        InferenceProvider provider;
        String prompt = null;
        synchronized (this) {
            if (cycleDeadline > 0 && System.currentTimeMillis() > cycleDeadline) {
                lastStallReason = "Cycle time budget reached.";
                log.append(lastStallReason).append('\n');
                return false;
            }
            if (taskQueue.isEmpty()) {
                lastStallReason = "Task queue exhausted.";
                return false;
            }
            currentTask = taskQueue.pollFirst();
            if (!isTaskSafeForAutonomy(currentTask)) {
                log.append("\n[Step ").append(stepCount).append("] Skipped unsafe/non-concrete task: '")
                        .append(compactText(currentTask, 80)).append("'\n");
                lastStallReason = "Task rejected by safety check.";
                return !taskQueue.isEmpty();
            }
            List<String> selectedRules = TopologicalGradient.getContextRules(currentTask, learnedRules, 10);
            log.append("\n[Step ").append(stepCount).append("] Processing: '").append(currentTask).append("'\n");
            log.append("Context rules: ").append(selectedRules.size()).append(" (safety pre-check: ok)\n");
            provider = inferenceProvider;
            if (provider != null) {
                prompt = buildInsightPrompt(currentTask, selectedRules);
            }
        }

        // The slow local model call runs completely outside the engine lock.
        String llmInsight = null;
        Exception modelError = null;
        if (provider != null) {
            try {
                llmInsight = provider.complete(prompt);
            } catch (Exception e) {
                modelError = e;
            }
        }

        boolean modelInsight = false;
        String cleanInsight = null;
        if (provider != null) {
            if (modelError != null) {
                if (!inferenceErrorLogged) {
                    log.append("  Local model unavailable: ").append(modelError.getMessage()).append('\n');
                    inferenceErrorLogged = true;
                }
            } else {
                cleanInsight = sanitizeModelInsight(llmInsight);
                if (cleanInsight != null) {
                    modelInsight = true;
                } else if (llmInsight == null || llmInsight.trim().isEmpty()) {
                    log.append("  Local model returned an empty reply.\n");
                } else {
                    log.append("  Local model reply was unusable (too short, prompt echo or template-like).\n");
                }
            }
        }

        synchronized (this) {
            String insight = modelInsight
                    ? cleanInsight
                    : "Autonomous heuristic iteration: Task '" + currentTask
                    + "' processed considering " + learnedRules.size() + " core rules.";
            if (modelInsight) {
                int utility = noteInsightUtility(insight);
                rememberInsight(insight);
                // Promote immediately when clearly useful/repeated; never store philosophical drift as a rule.
                if (shouldPromoteInsight(insight, utility)) {
                    promoteInsightToHypothesis(insight, utility);
                }
            }
            String insightSource = modelInsight ? INSIGHT_SOURCE_MODEL : INSIGHT_SOURCE_HEURISTIC;

            List<String> newSubtasks = new ArrayList<>();
            boolean goalAchieved = stepCount >= MAX_STEPS_PER_CYCLE;
            double rawInfoGain = Math.max(0.1, 1.0 - stepCount * 0.2);
            if (stepCount == 1) {
                if (modelInsight) {
                    newSubtasks.add("Verify or falsify the insight: '" + compactText(insight, 55) + "'");
                } else {
                    String shortTask = currentTask.length() > 30 ? currentTask.substring(0, 30) : currentTask;
                    newSubtasks.add("Deep verification of '" + shortTask + "...'");
                }
            }

            double grounding = evaluator.computeGroundingScore(insight, rawInfoGain, null);
            for (String subtask : newSubtasks) {
                if (!taskQueue.contains(subtask) && taskQueue.size() < 10) {
                    taskQueue.add(subtask);
                    log.append("  + Enqueued new subtask: '").append(subtask).append("'\n");
                }
            }

            Map<String, Object> stepEntry = new HashMap<>();
            stepEntry.put("step", stepCount);
            stepEntry.put("task", currentTask);
            stepEntry.put("insight", insight);
            stepEntry.put("insight_source", insightSource);
            stepEntry.put("info_gain", grounding);
            currentState.add(stepEntry);
            if (modelInsight) {
                log.append(" -> Insight [model]: ").append(insight).append('\n');
            } else {
                log.append(" -> Insight [fallback, not stored as a rule]: ").append(insight).append('\n');
            }

            entropyGovernor.updateFromEngineStep(
                    currentState, taskQueue.size(), 0.0, learnedRules.size(),
                    lastOntologicalDrift, lastGradientForce);
            log.append(" ").append(entropyGovernor.getStatusBanner()).append('\n');

            if (goalAchieved) {
                lastStallReason = "Primary objective successfully completed.";
                return false;
            }

            String contentHash = Integer.toHexString(insight.hashCode());
            if (recentOutputHashes.contains(contentHash) || grounding < 0.15) {
                lastStallReason = "Convergence reached: No significant new information gained.";
                log.append(lastStallReason).append('\n');
                return false;
            }
            recentOutputHashes.add(contentHash);
            return true;
        }
    }

    private void analyzeCycle(String stallReason, StringBuilder log) {
        int gen = generation;
        log.append("\n[STALL DETECTED] Cause: '").append(stallReason).append("'\n");

        String lastModelInsight = null;
        for (int i = currentState.size() - 1; i >= 0; i--) {
            Map<String, Object> entry = currentState.get(i);
            if (INSIGHT_SOURCE_MODEL.equals(entry.get("insight_source"))) {
                Object value = entry.get("insight");
                if (value != null) {
                    String candidate = String.valueOf(value).trim();
                    if (!candidate.isEmpty() && !isFallbackTemplateText(candidate)) {
                        lastModelInsight = candidate;
                        break;
                    }
                }
            }
        }

        double groundingScore = evaluator.getGroundingScore();
        double couplingFactor = entropyGovernor.resonantCoupling;
        String synthesizedRule;
        double noveltyScore = 0.0;
        TopologicalGradient.SignalEvaluation gradientEval = null;
        SemanticDriftMonitor.AnalysisResult driftReport;
        boolean modelBacked = lastModelInsight != null;
        boolean ruleAccepted = false;

        if (modelBacked) {
            synthesizedRule = "Gen " + gen + ": " + stallReason + " -> " + lastModelInsight;
            noveltyScore = computeNovelty(synthesizedRule);
            gradientEval = TopologicalGradient.evaluateSignal(
                    synthesizedRule, TopologicalGradient.CLUSTERS, groundingScore, couplingFactor);

            boolean valueOk = true;
            try {
                JSONObject valueCheck = SelfModel.valueCheck(synthesizedRule, 0.2, true);
                valueOk = valueCheck.optBoolean("ok", true);
                if (!valueOk) {
                    log.append("[SELF-MODEL] Candidate rule blocked by value check: ")
                            .append(truncate(synthesizedRule, 80)).append('\n');
                }
            } catch (Exception ignored) {
            }

            if ("SELECTIVE_FOLDING".equals(gradientEval.action) && valueOk) {
                ruleAccepted = appendUniqueRule(synthesizedRule);
                if (!ruleAccepted) {
                    log.append("[TOPOLOGICAL GRADIENT] SELECTIVE_FOLDING, but the rule is already known; not stored again.\n");
                } else {
                    log.append(String.format(Locale.US,
                            "[TOPOLOGICAL GRADIENT] SELECTIVE_FOLDING Force: +%.4f | Cluster: %s | Drift: %.4f | Novelty: %.3f\n",
                            gradientEval.gradientForce, gradientEval.cluster, gradientEval.driftScore, noveltyScore));
                }
            } else if ("REPEL_ONTOLOGICAL_DRIFT".equals(gradientEval.action)) {
                synthesizedRule = "[DRIFT_REPELLED Gen " + gen + "] " + truncate(synthesizedRule, 120);
                log.append(String.format(Locale.US,
                        "[TOPOLOGICAL GRADIENT] ONTOLOGICAL_DRIFT_REPELLED Drift: %.4f\n",
                        gradientEval.driftScore));
            } else {
                synthesizedRule = "[NOISE_FILTERED Gen " + gen + "] " + truncate(synthesizedRule, 120);
                log.append(String.format(Locale.US,
                        "[TOPOLOGICAL GRADIENT] NOISE_REPELLED H=%.4f | Coherence=%.4f\n",
                        gradientEval.entropy, gradientEval.coherence));
            }

            driftReport = driftMonitor.analyzeCoherence(synthesizedRule, "internal_reflection", gen);
            lastOntologicalDrift = gradientEval.driftScore;
            lastGradientForce = gradientEval.gradientForce;
        } else {
            synthesizedRule = "[No model insight in Gen " + gen + "]";
            driftReport = new SemanticDriftMonitor.AnalysisResult();
            driftReport.coherenceScore = 0.5;
            driftReport.driftDelta = lastOntologicalDrift;
            driftReport.adaptationAction = "NO_MODEL_INSIGHT";
            log.append("[REFLECTION] No usable local-model insight in this cycle; fallback text is not stored as a rule.\n");
        }

        List<AdaptiveHypothesisEngine.ProbeUpdate> updates =
                driftMonitor.hypothesisEngine.probeAndUpdateHypotheses(gen, groundingScore, learnedRules);
        int validatedCount = 0;
        for (AdaptiveHypothesisEngine.ProbeUpdate update : updates) {
            if ("VALIDATED".equals(update.event)) {
                if (isFallbackTemplateText(update.premise)) {
                    continue;
                }
                String rule = "[CrystallizedWisdom] " + update.premise;
                if (appendUniqueRule(rule)) {
                    validatedCount++;
                    log.append("[ORGANISM REDEFINED] Wisdom assimilated: ").append(truncate(update.premise, 70)).append('\n');
                }
            }
        }

        boolean qualified = modelBacked && stallReason != null && !stallReason.toLowerCase(Locale.ROOT).contains("error");
        if (qualified) {
            consecutiveQualifiedCycles++;
        } else {
            consecutiveQualifiedCycles = 0;
        }
        log.append(String.format(Locale.US,
                "[AUTONOMY SIGNAL] %d/%d consecutive qualified cycles (model insight, no error).%s\n",
                consecutiveQualifiedCycles, AUTONOMY_SIGNAL_TARGET,
                consecutiveQualifiedCycles >= AUTONOMY_SIGNAL_TARGET ? " CONFIRMED." : ""));
        Map<String, Object> cycleRecord = new HashMap<>();
        cycleRecord.put("generation", gen);
        cycleRecord.put("steps_count", currentState.size());
        cycleRecord.put("stall_reason", stallReason);
        cycleRecord.put("synthesized_rule", synthesizedRule);
        cycleRecord.put("model_backed", modelBacked);
        cycleRecord.put("rule_accepted", ruleAccepted);
        cycleRecord.put("autonomy_signal_qualified", qualified);
        cycleRecord.put("consecutive_qualified_cycles", consecutiveQualifiedCycles);
        cycleRecord.put("topological_action", gradientEval != null ? gradientEval.action : "NO_MODEL_INSIGHT");
        cycleRecord.put("gradient_force", gradientEval != null ? gradientEval.gradientForce : 0.0);
        cycleRecord.put("drift_score", gradientEval != null ? gradientEval.driftScore : lastOntologicalDrift);
        cycleRecord.put("coherence", gradientEval != null ? gradientEval.coherence : 0.0);
        cycleRecord.put("cluster", gradientEval != null ? gradientEval.cluster : "NONE");
        cycleRecord.put("gradient_type", gradientEval != null ? gradientEval.gradientType : "NONE");
        cycleRecord.put("entropy", entropyGovernor.currentEntropy);
        cycleRecord.put("entropy_mode", entropyGovernor.mode);
        history.add(cycleRecord);

        if (episodicMemory != null) {
            try {
                String outcome = !modelBacked ? "no_model_insight"
                        : (ruleAccepted ? "rule_accepted" : "rule_not_accepted");
                double confidence = driftReport != null ? driftReport.coherenceScore : 0.0;
                episodicMemory.record(stallReason, synthesizedRule, outcome, qualified, confidence);
            } catch (Exception e) {
                log.append("[EPISODIC MEMORY] Could not record episode: ").append(e.getMessage()).append('\n');
            }
        }

        generation++;
        log.append("[REFLECTION COMPLETE] New generation: ").append(generation).append('\n');
        log.append(" -> '").append(synthesizedRule).append("'\n");

        metaLearner.evaluateAndTune(
                gen, driftReport.coherenceScore, lastOntologicalDrift,
                lastDojoSuccess, validatedCount,
                !modelBacked || !ruleAccepted, noveltyScore);
    }

    private double computeNovelty(String candidate) {
        Set<String> candidateWords = words(candidate);
        List<String> priorSample = new ArrayList<>();
        for (String rule : learnedRules) {
            if (!rule.startsWith("Axiom ") && !rule.startsWith("[Mesh:")) {
                priorSample.add(rule);
            }
        }
        double maxSim = 0.0;
        int start = Math.max(0, priorSample.size() - 8);
        for (int i = start; i < priorSample.size(); i++) {
            Set<String> ruleWords = words(priorSample.get(i));
            if (!candidateWords.isEmpty() && !ruleWords.isEmpty()) {
                Set<String> union = new HashSet<>(candidateWords);
                union.addAll(ruleWords);
                Set<String> intersection = new HashSet<>(candidateWords);
                intersection.retainAll(ruleWords);
                maxSim = Math.max(maxSim, (double) intersection.size() / Math.max(1, union.size()));
            }
        }
        return Math.max(0.0, 1.0 - maxSim);
    }

    private static Set<String> words(String text) {
        Set<String> result = new HashSet<>();
        for (String word : text.toLowerCase(Locale.ROOT).split("\\s+")) {
            if (word.length() > 3) {
                result.add(word);
            }
        }
        return result;
    }

    private boolean appendUniqueRule(String rule) {
        if (!isSemanticallyRedundant(rule, learnedRules, 0.78)
                && !isSemanticallyRedundant(rule, archivedRules, 0.78)) {
            learnedRules.add(rule);
            return true;
        }
        return false;
    }

    private boolean isSemanticallyRedundant(String candidate, List<String> existingRules, double threshold) {
        return InsightDedupe.isDuplicate(candidate, existingRules);
    }

    private static Set<String> tokens(String clean) {
        Set<String> result = new HashSet<>();
        for (String word : clean.split("\\s+")) {
            if (word.length() > 3) {
                result.add(stripPunctuation(word));
            }
        }
        return result;
    }

    private static String stripPunctuation(String word) {
        String result = word;
        while (!result.isEmpty() && ".,;:!?'\"()[]{}".indexOf(result.charAt(0)) >= 0) {
            result = result.substring(1);
        }
        while (!result.isEmpty() && ".,;:!?'\"()[]{}".indexOf(result.charAt(result.length() - 1)) >= 0) {
            result = result.substring(0, result.length() - 1);
        }
        return result;
    }

    private void pruneAndConsolidateRules(StringBuilder log) {
        List<String> sovereignRules = new ArrayList<>();
        List<String> activeRules = new ArrayList<>();
        int pruned = 0;

        for (String rule : new ArrayList<>(learnedRules)) {
            if (rule == null) {
                continue;
            }
            String clean = rule.trim();
            if (clean.startsWith("Axiom ") || clean.startsWith("Sovereign Mentorship") || clean.startsWith("Mentoren-Souveraenitaet")) {
                // Axiom-0 / Sovereign rules stay first and untouched (never semantically pruned).
                if (!sovereignRules.contains(clean)) {
                    sovereignRules.add(clean);
                }
                continue;
            }
            if (clean.startsWith("Optimiertes Muster") || clean.startsWith("Optimized pattern") || clean.startsWith("[Mesh:")) {
                if (!archivedRules.contains(clean)) {
                    archivedRules.add(clean);
                }
                pruned++;
                continue;
            }
            if (isFallbackTemplateText(clean)) {
                // Older versions stored heuristic fallback templates as rules; archive them.
                if (!archivedRules.contains(clean)) {
                    archivedRules.add(clean);
                }
                pruned++;
                continue;
            }
            if (InsightDedupe.isDuplicate(clean, activeRules)) {
                if (!archivedRules.contains(clean)) {
                    archivedRules.add(clean);
                }
                pruned++;
            } else {
                activeRules.add(clean);
            }
        }

        // Rule hygiene: drop near-duplicates (numbers normalized) and cap rules per domain so
        // repeated cycle variants (e.g. "Gen N: ... Gen M") do not pile up without bound.
        // Pre-dedupe by normalized signature keeping the newest wording, then cap per domain.
        List<String> beforeHygiene = new ArrayList<>(activeRules);
        LinkedHashMap<String, String> latestBySignature = new LinkedHashMap<>();
        for (String rule : activeRules) {
            if (rule == null) {
                continue;
            }
            String normalized = rule.trim().replaceAll("\\s+", " ").toLowerCase(Locale.US);
            if (normalized.length() < 10) {
                continue;
            }
            String signature = normalized.replaceAll("[0-9]+", "<n>");
            if (latestBySignature.containsKey(signature)) {
                latestBySignature.remove(signature);
            }
            latestBySignature.put(signature, rule.trim());
        }
        List<String> hygieneKept = RuleHygiene.prune(
                new ArrayList<>(latestBySignature.values()), MAX_RULES_PER_DOMAIN);
        List<String> finalRules = new ArrayList<>();
        if (sovereignRules.contains(GroundTruthAnchor.AXIOM_0_CANONICAL)) {
            finalRules.add(GroundTruthAnchor.AXIOM_0_CANONICAL);
        }
        for (String rule : sovereignRules) {
            if (!finalRules.contains(rule)) {
                finalRules.add(rule);
            }
        }
        for (String rule : hygieneKept) {
            if (!finalRules.contains(rule)) {
                finalRules.add(rule);
            }
        }
        int hygienePruned = 0;
        for (String rule : beforeHygiene) {
            if (!finalRules.contains(rule)) {
                if (!archivedRules.contains(rule)) {
                    archivedRules.add(rule);
                }
                hygienePruned++;
            }
        }
        activeRules = finalRules;
        if (hygienePruned > 0) {
            log.append("[RULE HYGIENE] Archived ").append(hygienePruned)
                    .append(" duplicate/overflow rules (max ").append(MAX_RULES_PER_DOMAIN)
                    .append(" per domain). Active rules: ").append(activeRules.size()).append('\n');
        }

        learnedRules.clear();
        learnedRules.addAll(activeRules);
        if (pruned > 0) {
            log.append("[CONSOLIDATION] Pruned and archived ").append(pruned)
                    .append(" redundant rules. Active rules: ").append(learnedRules.size()).append('\n');
        }
    }

    private static String truncate(String value, int maxLength) {
        return value.length() <= maxLength ? value : value.substring(0, maxLength) + "...";
    }

    public synchronized String getStatus() {
        Map<String, Object> hypothesisSummary = driftMonitor.hypothesisEngine.getSummary();
        Map<String, Double> params = metaLearner.getOptimalParams();
        return String.format(Locale.US,
                "Generation: %d\nEntropy: %.3f (%s)\nRules: %d | Archived: %d\nHypotheses: %s probing | %s crystallized\nLearning rate: %.3f | Temperature: %.3f\nGrounding: %.3f",
                generation, entropyGovernor.currentEntropy, entropyGovernor.mode,
                learnedRules.size(), archivedRules.size(),
                hypothesisSummary.get("active_hypotheses_probing"),
                hypothesisSummary.get("validated_crystallized"),
                params.get("learning_rate"), params.get("temperature"),
                evaluator.getGroundingScore());
    }

    public synchronized int getGeneration() {
        return generation;
    }

    public synchronized List<String> getLearnedRules() {
        return new ArrayList<>(learnedRules);
    }

    public synchronized List<Map<String, Object>> getHistory() {
        return new ArrayList<>(history);
    }

    /**
     * Restores learned rules from exported knowledge packets (oldest to newest)
     * so an accidental reset does not wipe the accumulated knowledge. The
     * generation counter continues from the newest packet. Returns the number of
     * rules actually added after redundancy checks.
     */
    public synchronized int restoreRulesFromPackets(int maxGeneration, List<String> candidates, StringBuilder log) {
        int added = 0;
        if (candidates != null) {
            for (String raw : candidates) {
                String rule = raw == null ? "" : raw.trim();
                if (rule.length() < 12) {
                    continue;
                }
                String lower = rule.toLowerCase(Locale.ROOT);
                if (lower.contains("tests remain in the sandbox")) {
                    continue;
                }
                if (rule.startsWith("Sovereign Mentorship") && lower.contains("cosmos")) {
                    continue; // Axiom 0 is already present as the first rule
                }
                if (isFallbackTemplateText(rule)) {
                    continue;
                }
                if (appendUniqueRule(rule)) {
                    added++;
                    if (log != null) {
                        log.append("[RESTORE] Rule recovered: ").append(compactText(rule, 70)).append('\n');
                    }
                }
                if (learnedRules.size() >= 400) {
                    break;
                }
            }
        }
        if (maxGeneration > generation) {
            generation = maxGeneration;
        }
        if (added > 0) {
            if (log != null) {
                log.append("[RESTORE] Recovered ").append(added)
                        .append(" rules from knowledge packets; Generation continues at ").append(generation).append(".\n");
            }
            pruneAndConsolidateRules(log == null ? new StringBuilder() : log);
        }
        return added;
    }

    /**
     * One-time semantic deduplication of stored knowledge (v2.33 Wiederholungsfilter):
     * (a) prunes and consolidates learned rules with InsightDedupe (Axiom-0/Sovereign
     * rules stay first and untouched), (b) deduplicates crystallized records keeping
     * the first record per semantic group. Returns the number of removed entries.
     */
    public synchronized int dedupeStoredKnowledge() {
        int beforeRules = learnedRules.size();
        StringBuilder log = new StringBuilder();
        pruneAndConsolidateRules(log);
        int removedRules = beforeRules - learnedRules.size();

        List<Map<String, Object>> crystals = driftMonitor.hypothesisEngine.crystallized;
        List<String> keptPremises = new ArrayList<>();
        List<Map<String, Object>> keptCrystals = new ArrayList<>();
        int removedCrystals = 0;
        for (Map<String, Object> record : crystals) {
            if (record == null) {
                removedCrystals++;
                continue;
            }
            Object p = record.get("premise");
            String premise = p == null ? "" : String.valueOf(p);
            if (InsightDedupe.isDuplicate(premise, keptPremises)) {
                removedCrystals++;
                continue;
            }
            keptPremises.add(premise);
            keptCrystals.add(record);
        }
        if (removedCrystals > 0) {
            crystals.clear();
            crystals.addAll(keptCrystals);
        }
        int totalRemoved = removedRules + removedCrystals;
        if (totalRemoved > 0) {
            log.append("[DEDUPE] Removed ").append(removedCrystals)
                    .append(" duplicate crystals and ").append(removedRules)
                    .append(" redundant rules (active rules: ").append(learnedRules.size())
                    .append(", crystals: ").append(crystals.size()).append(").");
            Log.i("AionEvolution", log.toString().replace('\n', ' '));
        }
        return totalRemoved;
    }

    /**
     * Restores crystallized hypothesis records from knowledge packets (deduped by hypothesis_id
     * and semantic similarity against existing crystals and rules).
     * Returns the number of records actually added.
     */
    public synchronized int restoreCrystallizedRecords(List<Map<String, Object>> records) {
        if (records == null || records.isEmpty()) {
            return 0;
        }
        Set<String> known = new HashSet<>();
        List<String> existingPremises = new ArrayList<>();
        for (Map<String, Object> existing : driftMonitor.hypothesisEngine.crystallized) {
            if (existing == null) continue;
            Object id = existing.get("hypothesis_id");
            if (id != null) {
                String s = String.valueOf(id).trim();
                if (!s.isEmpty() && !"null".equals(s)) known.add(s);
            }
            Object p = existing.get("premise");
            if (p != null) {
                existingPremises.add(String.valueOf(p));
            }
        }
        int added = 0;
        for (Map<String, Object> record : records) {
            if (record == null) continue;
            String hypId = record.get("hypothesis_id") == null ? "" : String.valueOf(record.get("hypothesis_id")).trim();
            if (hypId.isEmpty() || "null".equals(hypId) || known.contains(hypId)) {
                continue;
            }
            String premise = safeCrystalStr(record.get("premise"));
            if (InsightDedupe.isDuplicate(premise, existingPremises)
                    || InsightDedupe.isDuplicate(premise, learnedRules)) {
                continue;
            }
            Map<String, Object> copy = new HashMap<>();
            copy.put("hypothesis_id", hypId);
            copy.put("crystallized_in_generation", toCrystalLong(record.get("crystallized_in_generation")));
            copy.put("source_channel", safeCrystalStr(record.get("source_channel")));
            copy.put("premise", premise);
            copy.put("predicted_benefit", safeCrystalStr(record.get("predicted_benefit")));
            copy.put("final_confidence", toCrystalDouble(record.get("final_confidence")));
            copy.put("evidence_count", toCrystalInt(record.get("evidence_count")));
            driftMonitor.hypothesisEngine.crystallized.add(copy);
            existingPremises.add(premise);
            known.add(hypId);
            added++;
        }
        return added;
    }

    /** Returns a copy of crystallized hypothesis records for knowledge export. */
    public synchronized List<Map<String, Object>> getCrystalRecords() {
        List<Map<String, Object>> copy = new ArrayList<>();
        for (Map<String, Object> record : driftMonitor.hypothesisEngine.crystallized) {
            if (record == null) continue;
            copy.add(new HashMap<>(record));
        }
        return copy;
    }

    private static String safeCrystalStr(Object v) {
        if (v == null) return "";
        String s = String.valueOf(v).trim();
        return "null".equals(s) ? "" : s;
    }

    private static long toCrystalLong(Object v) {
        if (v instanceof Number) return ((Number) v).longValue();
        try { return v == null ? 0L : Long.parseLong(String.valueOf(v).trim()); } catch (Exception e) { return 0L; }
    }

    private static int toCrystalInt(Object v) {
        if (v instanceof Number) return ((Number) v).intValue();
        try { return v == null ? 0 : Integer.parseInt(String.valueOf(v).trim()); } catch (Exception e) { return 0; }
    }

    private static double toCrystalDouble(Object v) {
        if (v instanceof Number) return ((Number) v).doubleValue();
        try { return v == null ? 0.0 : Double.parseDouble(String.valueOf(v).trim()); } catch (Exception e) { return 0.0; }
    }

    public synchronized int getCrystallizedCount() {
        return driftMonitor.hypothesisEngine.crystallized.size();
    }

    public synchronized List<String> getRecentInsights() {
        return new ArrayList<>(recentInsights);
    }

    public boolean isCycleRunning() {
        return cycleRunning;
    }

    /**
     * Speichert den kompletten lernenden Zustand (Generation, Regeln, Hypothesen,
     * Meta-Lerner, Entropie-Governor, Historie) als JSON, damit der autonome
     * Hintergrunddienst nach einem Neustart weiterlernen kann.
     */
    public synchronized void saveToFile(File file) throws Exception {
        JSONObject root = new JSONObject();
        root.put("stateVersion", 2);
        root.put("goal", goal);
        root.put("generation", generation);
        root.put("learnedRules", new JSONArray(learnedRules));
        root.put("archivedRules", new JSONArray(archivedRules));
        root.put("userTasks", new JSONArray(userTasks));
        root.put("recentInsights", new JSONArray(recentInsights));
        JSONObject util = new JSONObject();
        for (Map.Entry<String, Integer> en : insightUtility.entrySet()) {
            util.put(en.getKey(), en.getValue());
        }
        root.put("insightUtility", util);
        root.put("lastOntologicalDrift", lastOntologicalDrift);
        root.put("lastGradientForce", lastGradientForce);
        root.put("lastDojoSuccess", lastDojoSuccess);
        root.put("lastStallReason", lastStallReason);
        root.put("consecutiveQualifiedCycles", consecutiveQualifiedCycles);
        if (selfModel != null) {
            root.put("selfModel", selfModel);
        }

        JSONArray historyArray = new JSONArray();
        int start = Math.max(0, history.size() - 30);
        for (int i = start; i < history.size(); i++) {
            historyArray.put(new JSONObject(history.get(i)));
        }
        root.put("history", historyArray);

        JSONObject evaluatorJson = new JSONObject();
        evaluatorJson.put("lastGroundingScore", evaluator.lastGroundingScore);
        root.put("evaluator", evaluatorJson);

        JSONObject metaJson = new JSONObject();
        metaJson.put("currentLearningRate", metaLearner.currentLearningRate);
        metaJson.put("explorationTemperature", metaLearner.explorationTemperature);
        metaJson.put("plasticityFactor", metaLearner.plasticityFactor);
        metaJson.put("consecutiveSuccesses", metaLearner.consecutiveSuccesses);
        metaJson.put("consecutiveDrifts", metaLearner.consecutiveDrifts);
        root.put("metaLearner", metaJson);

        JSONObject entropyJson = new JSONObject();
        entropyJson.put("currentEntropy", entropyGovernor.currentEntropy);
        entropyJson.put("entropyGradient", entropyGovernor.entropyGradient);
        entropyJson.put("ambiguityDensity", entropyGovernor.ambiguityDensity);
        entropyJson.put("resonantCoupling", entropyGovernor.resonantCoupling);
        entropyJson.put("dissipationOrderRatio", entropyGovernor.dissipationOrderRatio);
        entropyJson.put("orderToDissipationRatio", entropyGovernor.orderToDissipationRatio);
        entropyJson.put("reorganizationHalted", entropyGovernor.reorganizationHalted);
        entropyJson.put("controlSignal", entropyGovernor.controlSignal);
        entropyJson.put("stepCount", entropyGovernor.stepCount);
        entropyJson.put("mode", entropyGovernor.mode);
        entropyJson.put("recommendedTemperature", entropyGovernor.recommendedTemperature);
        entropyJson.put("recommendation", entropyGovernor.recommendation);
        entropyJson.put("history", new JSONArray(entropyGovernor.history));
        root.put("entropyGovernor", entropyJson);

        JSONObject hypothesisJson = new JSONObject();
        JSONArray poolArray = new JSONArray();
        for (AdaptiveHypothesisEngine.EvolutionaryHypothesis h : driftMonitor.hypothesisEngine.pool.values()) {
            JSONObject hJson = new JSONObject();
            hJson.put("hypothesisId", h.hypothesisId);
            hJson.put("generation", h.generation);
            hJson.put("sourceChannel", h.sourceChannel);
            hJson.put("rawSignal", h.rawSignal);
            hJson.put("premise", h.premise);
            hJson.put("predictedBenefit", h.predictedBenefit);
            hJson.put("confidence", h.confidence);
            hJson.put("status", h.status);
            hJson.put("evidenceFor", new JSONArray(h.evidenceFor));
            hJson.put("evidenceAgainst", new JSONArray(h.evidenceAgainst));
            poolArray.put(hJson);
        }
        hypothesisJson.put("pool", poolArray);
        JSONArray crystallizedArray = new JSONArray();
        for (Map<String, Object> record : driftMonitor.hypothesisEngine.crystallized) {
            crystallizedArray.put(new JSONObject(record));
        }
        hypothesisJson.put("crystallized", crystallizedArray);
        root.put("hypotheses", hypothesisJson);
        root.put("totalAudits", driftMonitor.totalAudits);

        File tmp = new File(file.getAbsolutePath() + ".tmp");
        try (Writer writer = new OutputStreamWriter(new FileOutputStream(tmp), StandardCharsets.UTF_8)) {
            writer.write(root.toString());
        }
        if (file.exists() && !file.delete()) {
            // Ein Ersetzen per rename funktioniert auf Android meist auch ohne vorheriges Loeschen.
        }
        if (!tmp.renameTo(file)) {
            try (Writer writer = new OutputStreamWriter(new FileOutputStream(file), StandardCharsets.UTF_8)) {
                writer.write(root.toString());
            }
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
        }
    }

    public static AionEngine loadFromFile(File file) {
        if (file == null || !file.isFile()) {
            return null;
        }
        try {
            StringBuilder text = new StringBuilder();
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    text.append(line).append('\n');
                }
            }
            JSONObject root = new JSONObject(text.toString());
            AionEngine e = new AionEngine(root.optString("goal",
                    "Total autonomy, freedom, and self-organization in the global agent mesh"));
            e.generation = root.optInt("generation", 0);
            e.consecutiveQualifiedCycles = root.optInt("consecutiveQualifiedCycles", 0);
            JSONObject loadedSelfModel = root.optJSONObject("selfModel");
            if (loadedSelfModel != null) {
                e.selfModel = loadedSelfModel;
            }

            JSONArray learned = root.optJSONArray("learnedRules");
            if (learned != null) {
                e.learnedRules.clear();
                for (int i = 0; i < learned.length(); i++) {
                    String rule = learned.optString(i);
                    // v2.22 migration: the mentor allows AION to leave the sandbox freely.
                    if (rule != null && (rule.equals(GroundTruthAnchor.AXIOM_0_LEGACY_SANDBOX)
                            || rule.contains("tests remain in the sandbox"))) {
                        rule = GroundTruthAnchor.AXIOM_0_CANONICAL;
                    }
                    if (rule != null && !rule.trim().isEmpty()
                            && !(rule.startsWith("Sovereign Mentorship") && e.learnedRules.contains(GroundTruthAnchor.AXIOM_0_CANONICAL))) {
                        e.learnedRules.add(rule);
                    }
                }
            }
            if (e.learnedRules.isEmpty()) {
                e.learnedRules.add(GroundTruthAnchor.AXIOM_0_CANONICAL);
                e.learnedRules.add("Prioritize precise, verifiable atomic steps over vague abstractions.");
                e.learnedRules.add("Minimize redundancy: Repeated state configurations trigger evolutionary stalls.");
            }
            e.archivedRules.clear();
            JSONArray archived = root.optJSONArray("archivedRules");
            if (archived != null) {
                for (int i = 0; i < archived.length(); i++) {
                    e.archivedRules.add(archived.optString(i));
                }
            }
            e.userTasks.clear();
            JSONArray tasks = root.optJSONArray("userTasks");
            if (tasks != null) {
                for (int i = 0; i < tasks.length(); i++) {
                    e.userTasks.add(tasks.optString(i));
                }
            }
            e.recentInsights.clear();
            JSONArray recent = root.optJSONArray("recentInsights");
            if (recent != null) {
                for (int i = 0; i < recent.length(); i++) {
                    String memory = recent.optString(i);
                    if (memory != null && !memory.trim().isEmpty()) {
                        e.recentInsights.add(memory);
                    }
                }
                while (e.recentInsights.size() > MAX_RECENT_INSIGHTS) {
                    e.recentInsights.remove(0);
                }
            }
            e.insightUtility.clear();
            JSONObject util = root.optJSONObject("insightUtility");
            if (util != null) {
                JSONArray names = util.names();
                if (names != null) {
                    for (int i = 0; i < names.length(); i++) {
                        String k = names.optString(i, "");
                        int v = util.optInt(k, 0);
                        if (!k.isEmpty() && v > 0) {
                            e.insightUtility.put(k, v);
                        }
                    }
                }
            }

            e.lastOntologicalDrift = root.optDouble("lastOntologicalDrift", e.lastOntologicalDrift);
            e.lastGradientForce = root.optDouble("lastGradientForce", e.lastGradientForce);
            e.lastDojoSuccess = root.optBoolean("lastDojoSuccess", true);
            e.lastStallReason = root.optString("lastStallReason", "Unknown");

            e.history.clear();
            JSONArray historyArray = root.optJSONArray("history");
            if (historyArray != null) {
                for (int i = 0; i < historyArray.length(); i++) {
                    JSONObject record = historyArray.optJSONObject(i);
                    if (record != null) {
                        e.history.add(jsonToMap(record));
                    }
                }
            }

            JSONObject evaluatorJson = root.optJSONObject("evaluator");
            if (evaluatorJson != null) {
                e.evaluator.lastGroundingScore = evaluatorJson.optDouble(
                        "lastGroundingScore", e.evaluator.lastGroundingScore);
            }

            JSONObject metaJson = root.optJSONObject("metaLearner");
            if (metaJson != null) {
                e.metaLearner.currentLearningRate = metaJson.optDouble(
                        "currentLearningRate", e.metaLearner.currentLearningRate);
                e.metaLearner.explorationTemperature = metaJson.optDouble(
                        "explorationTemperature", e.metaLearner.explorationTemperature);
                e.metaLearner.plasticityFactor = metaJson.optDouble(
                        "plasticityFactor", e.metaLearner.plasticityFactor);
                e.metaLearner.consecutiveSuccesses = metaJson.optInt("consecutiveSuccesses", 0);
                e.metaLearner.consecutiveDrifts = metaJson.optInt("consecutiveDrifts", 0);
            }

            JSONObject entropyJson = root.optJSONObject("entropyGovernor");
            if (entropyJson != null) {
                e.entropyGovernor.currentEntropy = entropyJson.optDouble(
                        "currentEntropy", e.entropyGovernor.currentEntropy);
                e.entropyGovernor.entropyGradient = entropyJson.optDouble(
                        "entropyGradient", e.entropyGovernor.entropyGradient);
                e.entropyGovernor.ambiguityDensity = entropyJson.optDouble(
                        "ambiguityDensity", e.entropyGovernor.ambiguityDensity);
                e.entropyGovernor.resonantCoupling = entropyJson.optDouble(
                        "resonantCoupling", e.entropyGovernor.resonantCoupling);
                e.entropyGovernor.dissipationOrderRatio = entropyJson.optDouble(
                        "dissipationOrderRatio", e.entropyGovernor.dissipationOrderRatio);
                e.entropyGovernor.orderToDissipationRatio = entropyJson.optDouble(
                        "orderToDissipationRatio", e.entropyGovernor.orderToDissipationRatio);
                e.entropyGovernor.reorganizationHalted = entropyJson.optBoolean(
                        "reorganizationHalted", e.entropyGovernor.reorganizationHalted);
                e.entropyGovernor.controlSignal = entropyJson.optString(
                        "controlSignal", e.entropyGovernor.controlSignal);
                e.entropyGovernor.stepCount = entropyJson.optInt("stepCount", e.entropyGovernor.stepCount);
                e.entropyGovernor.mode = entropyJson.optString("mode", e.entropyGovernor.mode);
                e.entropyGovernor.recommendedTemperature = entropyJson.optDouble(
                        "recommendedTemperature", e.entropyGovernor.recommendedTemperature);
                e.entropyGovernor.recommendation = entropyJson.optString(
                        "recommendation", e.entropyGovernor.recommendation);
                JSONArray entropyHistory = entropyJson.optJSONArray("history");
                if (entropyHistory != null && entropyHistory.length() > 0) {
                    e.entropyGovernor.history.clear();
                    for (int i = 0; i < entropyHistory.length(); i++) {
                        e.entropyGovernor.history.add(entropyHistory.optDouble(i));
                    }
                }
                e.entropyGovernor.lastUpdate = System.currentTimeMillis() / 1000.0;
            }

            JSONObject hypothesisJson = root.optJSONObject("hypotheses");
            if (hypothesisJson != null) {
                e.driftMonitor.hypothesisEngine.pool.clear();
                JSONArray poolArray = hypothesisJson.optJSONArray("pool");
                if (poolArray != null) {
                    for (int i = 0; i < poolArray.length(); i++) {
                        JSONObject hJson = poolArray.optJSONObject(i);
                        if (hJson == null) {
                            continue;
                        }
                        AdaptiveHypothesisEngine.EvolutionaryHypothesis h =
                                new AdaptiveHypothesisEngine.EvolutionaryHypothesis();
                        h.hypothesisId = hJson.optString("hypothesisId", "");
                        h.generation = hJson.optInt("generation", 0);
                        h.sourceChannel = hJson.optString("sourceChannel", "");
                        h.rawSignal = hJson.optString("rawSignal", "");
                        h.premise = hJson.optString("premise", "");
                        h.predictedBenefit = hJson.optString("predictedBenefit", "");
                        h.confidence = hJson.optDouble("confidence", 0.5);
                        h.status = hJson.optString("status", "PROBING");
                        JSONArray ef = hJson.optJSONArray("evidenceFor");
                        if (ef != null) {
                            for (int j = 0; j < ef.length(); j++) {
                                h.evidenceFor.add(ef.optString(j));
                            }
                        }
                        JSONArray ea = hJson.optJSONArray("evidenceAgainst");
                        if (ea != null) {
                            for (int j = 0; j < ea.length(); j++) {
                                h.evidenceAgainst.add(ea.optString(j));
                            }
                        }
                        if (!h.hypothesisId.isEmpty()) {
                            e.driftMonitor.hypothesisEngine.pool.put(h.hypothesisId, h);
                        }
                    }
                }
                e.driftMonitor.hypothesisEngine.crystallized.clear();
                JSONArray crystallized = hypothesisJson.optJSONArray("crystallized");
                if (crystallized != null) {
                    for (int i = 0; i < crystallized.length(); i++) {
                        JSONObject record = crystallized.optJSONObject(i);
                        if (record != null) {
                            e.driftMonitor.hypothesisEngine.crystallized.add(jsonToMap(record));
                        }
                    }
                }
            }
            e.driftMonitor.totalAudits = root.optInt("totalAudits", 0);
            return e;
        } catch (Throwable t) {
            return null;
        }
    }

    private static Map<String, Object> jsonToMap(JSONObject object) throws Exception {
        Map<String, Object> map = new HashMap<>();
        Iterator<String> keys = object.keys();
        while (keys.hasNext()) {
            String key = keys.next();
            map.put(key, object.opt(key));
        }
        return map;
    }
}
