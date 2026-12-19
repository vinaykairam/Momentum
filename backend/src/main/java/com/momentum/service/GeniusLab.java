package com.momentum.service;

import com.momentum.dto.Dtos.Flashcard;
import com.momentum.dto.Dtos.LabNeighbors;
import com.momentum.dto.Dtos.LessonRef;
import com.momentum.model.Item;
import com.momentum.model.ItemEffort;
import com.momentum.model.ItemImportance;
import com.momentum.model.ItemStatus;
import com.momentum.model.ItemType;
import com.momentum.model.Stream;
import com.momentum.model.StreamCategory;
import com.momentum.model.StreamType;
import com.momentum.repo.ItemRepository;
import com.momentum.repo.StreamRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.locks.ReentrantLock;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Lab: a stream that teaches math and physics one lesson at a time.
 *
 * <p>Each subject follows a fixed roadmap. Lessons alternate between subjects: finish a math
 * lesson and the next one is physics, and vice versa. Each lesson is an Item in the "Lab"
 * stream, written by Gemini when it is reached.
 */
@Service
public class GeniusLab {

    private static final Logger log = LoggerFactory.getLogger(GeniusLab.class);

    public static final String STREAM_NAME = "Lab";
    static final List<String> LEGACY_STREAM_NAMES = List.of("Genius Lab", "Math Me Genius");
    /** Lab lives inside Learn when that stream exists. */
    static final String PARENT_STREAM_NAME = "Learn";
    static final String STREAM_DESCRIPTION =
            "Math and physics from the very basics to genius level, alternating one lesson at a time";

    static final List<String> MATH_ROADMAP = List.of(
            // Foundations
            "Counting and place value",
            "Addition and subtraction",
            "Multiplication",
            "Division and remainders",
            "Order of operations",
            "Negative numbers",
            "Factors, multiples and primes",
            "Fractions",
            "Adding and subtracting fractions",
            "Multiplying and dividing fractions",
            "Decimals",
            "Percentages",
            "Ratios and proportions",
            "Exponents and powers",
            "Square roots",
            "Mental math tricks and estimation",
            // Pre-algebra and algebra
            "Variables and expressions",
            "Solving one-step equations",
            "Solving multi-step equations",
            "Inequalities",
            "The coordinate plane",
            "Linear functions and slope",
            "Graphing lines",
            "Systems of linear equations",
            "Polynomials",
            "Factoring polynomials",
            "Quadratic equations",
            "The quadratic formula",
            "Functions and function notation",
            "Exponential growth and decay",
            "Logarithms",
            // Geometry and trigonometry
            "Angles and lines",
            "Triangles",
            "The Pythagorean theorem",
            "Area and perimeter",
            "Circles",
            "Volume and surface area",
            "Similarity and congruence",
            "Right-triangle trigonometry: sine, cosine, tangent",
            "The unit circle",
            "Trigonometric identities",
            // Data and probability
            "Mean, median and mode",
            "Spread: range, variance and standard deviation",
            "Basic probability",
            "Counting: permutations and combinations",
            "Conditional probability and Bayes' rule",
            "Normal distribution",
            // Pre-calculus and calculus
            "Sequences and series",
            "Limits",
            "Derivatives: the idea of instantaneous change",
            "Derivative rules",
            "Applications of derivatives: optimization",
            "Integrals: area under a curve",
            "The fundamental theorem of calculus",
            "Integration techniques",
            "Differential equations",
            // Higher math
            "Vectors",
            "Matrices",
            "Linear transformations",
            "Eigenvalues and eigenvectors",
            "Complex numbers",
            "Logic and proof techniques",
            "Mathematical induction",
            "Sets and functions (rigorous)",
            "Number theory: modular arithmetic",
            "Graph theory",
            "Multivariable calculus: partial derivatives",
            "Real analysis: the epsilon-delta definition of a limit",
            "Abstract algebra: groups");

    static final List<String> PHYSICS_ROADMAP = List.of(
            // Foundations and motion
            "What physics is: measurement, units and the scientific method",
            "Scientific notation and orders of magnitude",
            "Motion: distance, displacement and speed",
            "Velocity and acceleration",
            "Free fall and gravity",
            "Vectors: adding forces and velocities",
            "Projectile motion",
            // Forces
            "Newton's first law: inertia",
            "Newton's second law: F = ma",
            "Newton's third law: action and reaction",
            "Friction",
            "Circular motion",
            "Universal gravitation and orbits",
            // Energy and momentum
            "Work and energy",
            "Kinetic and potential energy",
            "Conservation of energy",
            "Power",
            "Momentum and collisions",
            "Torque and levers",
            "Simple machines",
            // Matter, heat and waves
            "Pressure and fluids",
            "Buoyancy",
            "Temperature and heat",
            "The laws of thermodynamics",
            "Entropy",
            "Oscillations and simple harmonic motion",
            "Waves",
            "Sound",
            "Light and reflection",
            "Refraction and lenses",
            // Electricity and magnetism
            "Electric charge and Coulomb's law",
            "Electric fields",
            "Voltage, current and resistance",
            "Electric circuits",
            "Magnetism",
            "Electromagnetic induction",
            "Maxwell's equations and electromagnetic waves",
            // Modern physics
            "Special relativity: time dilation and length contraction",
            "Mass-energy equivalence: E = mc^2",
            "Inside the atom",
            "Photons and the photoelectric effect",
            "Wave-particle duality",
            "The uncertainty principle",
            "Nuclear physics and radioactivity",
            "General relativity: gravity as curved spacetime",
            "Particle physics and the Standard Model",
            "Cosmology: the Big Bang and the expanding universe");

    /** Subject order matters: flashcards are sorted by it. */
    static final Map<String, List<String>> SUBJECTS = new LinkedHashMap<>();

    static {
        SUBJECTS.put("Math", MATH_ROADMAP);
        SUBJECTS.put("Physics", PHYSICS_ROADMAP);
    }

    private static final Map<String, String> STORY_EXAMPLES = Map.of(
            "Math", "Napier and logarithms, Pythagoras, Fibonacci, Pascal and Fermat on probability, "
                    + "Newton and Leibniz on calculus",
            "Physics", "Galileo and falling bodies, Newton and gravity, Faraday and induction, "
                    + "Einstein and relativity, Marie Curie and radioactivity");

    /** Titles look like "Math 4: Division and remainders". Old "Lesson N:" titles are math. */
    private static final Pattern TITLE = Pattern.compile("^(Lesson|Math|Physics) (\\d+):");
    static final String FALLBACK_PREFIX = "Today's topic:";

    record Lesson(Item item, String subject, int number) {
    }

    private final ReentrantLock lock = new ReentrantLock();
    private final StreamRepository streams;
    private final ItemRepository items;
    private final ItemQueue queue;
    private final Gemini gemini;
    private final TransactionTemplate tx;

    public GeniusLab(StreamRepository streams, ItemRepository items, ItemQueue queue, Gemini gemini, TransactionTemplate tx) {
        this.streams = streams;
        this.items = items;
        this.queue = queue;
        this.gemini = gemini;
        this.tx = tx;
    }

    static Lesson parse(Item item) {
        Matcher m = TITLE.matcher(item.title);
        if (!m.find()) return null;
        String subject = m.group(1).equals("Lesson") ? "Math" : m.group(1);
        return new Lesson(item, subject, Integer.parseInt(m.group(2)));
    }

    Stream getOrCreateStream() {
        var existing = streams.findFirstByNameOrderByIdAsc(STREAM_NAME);
        if (existing.isPresent()) return existing.get();
        var legacy = streams.findFirstByNameInOrderByIdAsc(LEGACY_STREAM_NAMES);
        if (legacy.isPresent()) {
            Stream stream = legacy.get();
            stream.name = STREAM_NAME;
            stream.description = STREAM_DESCRIPTION;
            return streams.saveAndFlush(stream);
        }
        Stream stream = new Stream();
        stream.name = STREAM_NAME;
        stream.parentId = streams.findFirstByNameAndParentIdIsNull(PARENT_STREAM_NAME).map(p -> p.id).orElse(null);
        stream.description = STREAM_DESCRIPTION;
        stream.category = StreamCategory.everyday;
        stream.type = StreamType.long_term;
        stream.priorityWeight = 1.0;
        return streams.saveAndFlush(stream);
    }

    String generateLessonText(String subject, int number, int mathDone) {
        if (!gemini.available()) return null;
        List<String> roadmap = SUBJECTS.get(subject);
        String topic = roadmap.get(number - 1);
        List<String> previous = roadmap.subList(Math.max(0, number - 4), number - 1);
        String course;
        String mathNote;
        if (subject.equals("Math")) {
            course = "basic arithmetic to advanced mathematics";
            mathNote = "";
        } else {
            course = "everyday intuition to modern physics";
            List<String> known = MATH_ROADMAP.subList(0, Math.min(mathDone, MATH_ROADMAP.size()));
            mathNote = "The learner is studying math alongside this course and has so far covered: "
                    + (known.isEmpty() ? "nothing yet" : String.join(", ", known))
                    + ". Only use math they have covered; if the topic needs more, explain it in "
                    + "words and intuition, or introduce the bit of math needed very gently.\n";
        }
        String prompt = "Write " + subject + " lesson " + number + " of " + roadmap.size() + " in a course that takes an adult learner "
                + "from " + course + ". Today's topic: " + topic + ".\n"
                + (previous.isEmpty() ? "" : "Recent " + subject.toLowerCase() + " lessons covered: " + String.join(", ", previous) + ".\n")
                + mathNote
                + "\nStructure the lesson with these sections, in plain text (no markdown symbols like # or *), "
                + "each starting with its name in capitals on its own line:\n"
                + "THE STORY - include this section ONLY if the topic has a well-documented history involving "
                + "real, named people or specific historical events (for example " + STORY_EXAMPLES.get(subject) + "). "
                + "If it does, tell it in an engaging way: who, when and where, the real problem they were "
                + "stuck on, why the old way was painful, and how this idea changed things. Every person, "
                + "date and event must be historically factual. Never invent or imagine characters, names, "
                + "scenes, quotes or dialogue, and don't write 'imagine' or 'picture' scenarios. If the topic "
                + "has no such documented story, leave this section out entirely and start with THE IDEA.\n"
                + "THE IDEA - explain the concept simply and intuitively (as the answer to the problem in "
                + "the story, if there is one), building on earlier lessons.\n"
                + "WORKED EXAMPLE - one example solved step by step.\n"
                + "REAL WORLD - 2 or 3 concrete, practical situations where this is actually used "
                + "(money, cooking, building, games, sports, cars, phones, space and so on), with numbers.\n"
                + "PRACTICE - exactly 2 practice questions, at least one set in a real-world scenario.\n"
                + "ANSWERS - the answers to the 2 practice questions with a one-line explanation each.\n"
                + "\nKeep it focused: around 500 to 700 words with a story, or 300 to 450 without one.";
        try {
            String text = gemini.generate(null, prompt, 0.7, false, null, 60.0);
            return text.isEmpty() ? null : text;
        } catch (Gemini.GeminiException e) {
            log.warn("Lab lesson generation failed: {}", e.getMessage());
            return null;
        }
    }

    static String fallbackText(String topic) {
        return FALLBACK_PREFIX + " " + topic + ".\n\n"
                + "This lesson could not be written automatically (set GEMINI_API_KEY in backend/.env). "
                + "Study this topic from any source, then mark it done to unlock the next one.";
    }

    /** Alternate subjects after each lesson; fall back to whichever subject still has topics. */
    static String nextSubject(List<Lesson> lessons, Map<String, Integer> lastNumbers) {
        String latest = lessons.stream().max(Comparator.comparing(l -> l.item.id)).map(Lesson::subject).orElse("Physics");
        String other = latest.equals("Math") ? "Physics" : "Math";
        for (String subject : List.of(other, latest)) {
            if (lastNumbers.get(subject) < SUBJECTS.get(subject).size()) return subject;
        }
        return null;
    }

    /** Creates the next lesson if the stream has no unfinished lesson. Safe to call repeatedly. */
    public void queueNextLesson() {
        lock.lock();
        try {
            tx.executeWithoutResult(status -> queueNextLessonInTx());
        } finally {
            lock.unlock();
        }
    }

    private void queueNextLessonInTx() {
        Stream stream = getOrCreateStream();
        List<Lesson> lessons = items.findByStreamId(stream.id).stream().map(GeniusLab::parse).filter(l -> l != null).toList();
        Map<String, Integer> lastNumbers = new HashMap<>();
        SUBJECTS.keySet().forEach(s -> lastNumbers.put(s, 0));
        for (Lesson l : lessons) lastNumbers.merge(l.subject, l.number, Math::max);
        int mathDone = (int) lessons.stream()
                .filter(l -> l.subject.equals("Math") && l.item.status == ItemStatus.completed).count();

        List<Lesson> pending = lessons.stream().filter(l -> ItemQueue.QUEUED.contains(l.item.status)).toList();
        if (!pending.isEmpty()) {
            // A lesson queued before GEMINI_API_KEY was set gets written properly now.
            for (Lesson l : pending) {
                String description = l.item.description == null ? "" : l.item.description;
                if (l.number <= SUBJECTS.get(l.subject).size() && description.startsWith(FALLBACK_PREFIX)) {
                    String text = generateLessonText(l.subject, l.number, mathDone);
                    if (text != null) l.item.description = text;
                }
            }
            return;
        }

        String subject = nextSubject(lessons, lastNumbers);
        if (subject == null) return;
        int number = lastNumbers.get(subject) + 1;
        String topic = SUBJECTS.get(subject).get(number - 1);
        String text = generateLessonText(subject, number, mathDone);

        Item item = new Item();
        item.streamId = stream.id;
        item.title = subject + " " + number + ": " + topic;
        item.description = text != null ? text : fallbackText(topic);
        item.itemType = ItemType.course;
        item.status = ItemStatus.next;
        item.importance = ItemImportance.high;
        item.effortEstimate = ItemEffort.small;
        item.estimatedDuration = 20;
        item.queuePosition = queue.nextPosition(stream.id, ItemStatus.next);
        items.save(item);
    }

    public boolean isLabStream(Long streamId) {
        return streamId != null && streams.findById(streamId).map(s -> STREAM_NAME.equals(s.name)).orElse(false);
    }

    /** Previous and next lesson in the same subject, for browsing back through a subject. */
    @Transactional(readOnly = true)
    public LabNeighbors neighbors(Item item) {
        Lesson lesson = parse(item);
        if (lesson == null || !isLabStream(item.streamId)) return new LabNeighbors(null, null);
        Map<Integer, Item> byNumber = new HashMap<>();
        for (Item other : items.findByStreamId(item.streamId)) {
            Lesson parsed = parse(other);
            if (parsed != null && parsed.subject.equals(lesson.subject)) byNumber.put(parsed.number, other);
        }
        Item prev = byNumber.get(lesson.number - 1);
        Item next = byNumber.get(lesson.number + 1);
        return new LabNeighbors(prev == null ? null : new LessonRef(prev.id, prev.title),
                next == null ? null : new LessonRef(next.id, next.title));
    }

    /** Lesson section headings are short all-caps lines, e.g. "THE IDEA". */
    public static boolean isHeading(String text) {
        return !text.isEmpty() && text.length() <= 60 && text.equals(text.toUpperCase())
                && !text.equals(text.toLowerCase());
    }

    /** The body under an all-caps section heading such as "THE IDEA", up to the next heading. */
    static String lessonSection(String text, String heading) {
        List<String> lines = new ArrayList<>();
        boolean inside = false;
        for (String line : text.split("\\R", -1)) {
            String stripped = line.strip();
            if (isHeading(stripped)) {
                if (inside) break;
                inside = stripped.equals(heading);
                continue;
            }
            if (inside) lines.add(line);
        }
        return String.join("\n", lines).strip();
    }

    /** One card per completed Lab lesson, across all subjects: topic on the front, THE IDEA on the back. */
    @Transactional(readOnly = true)
    public List<Flashcard> flashcards() {
        List<Long> streamIds = streams.findByName(STREAM_NAME).stream().map(s -> s.id).toList();
        if (streamIds.isEmpty()) return List.of();
        List<String> subjectOrder = new ArrayList<>(SUBJECTS.keySet());
        List<Flashcard> cards = new ArrayList<>();
        for (Item item : items.findByStreamIdInAndStatus(streamIds, ItemStatus.completed)) {
            Lesson lesson = parse(item);
            if (lesson == null) continue;
            int colon = item.title.indexOf(':');
            String topic = colon >= 0 ? item.title.substring(colon + 1).strip() : item.title;
            String description = item.description == null ? "" : item.description;
            String idea = lessonSection(description, "THE IDEA");
            if (idea.isEmpty()) {
                // Older or fallback lessons without sections: use the text as-is.
                idea = description.replace(FALLBACK_PREFIX, "").strip();
            }
            cards.add(new Flashcard(item.id, lesson.subject, lesson.number, topic, idea,
                    item.updatedAt == null ? null : item.updatedAt.format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)));
        }
        cards.sort(Comparator.comparingInt((Flashcard c) -> {
            int index = subjectOrder.indexOf(c.subject());
            return index < 0 ? subjectOrder.size() : index;
        }).thenComparingInt(Flashcard::number));
        return cards;
    }
}
