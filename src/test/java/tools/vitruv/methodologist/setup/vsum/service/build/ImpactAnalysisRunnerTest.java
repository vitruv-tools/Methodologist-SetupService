package tools.vitruv.methodologist.setup.vsum.service.build;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import tools.vitruv.methodologist.setup.vsum.service.VsumBuildProperties;
import tools.vitruv.methodologist.setup.vsum.service.problem.BuildProblem;
import tools.vitruv.methodologist.setup.vsum.service.problem.BuildProblem.Source;
import tools.vitruv.methodologist.setup.vsum.service.project.ProjectLayout;

/** The analysis call runs a fake {@code mvn} script, so no analyser is needed. */
@EnabledOnOs({OS.LINUX, OS.MAC})
class ImpactAnalysisRunnerTest {

  private static final String REPORT = "analysis/target/impact-analysis.json";
  private static final String EXEC_LINE =
      "[INFO] --- exec:3.6.3:exec (impact-analysis) @ tools.vitruv.methodologisttemplate"
          + ".analysis ---";

  @TempDir Path directory;

  private Path projectRoot;
  private Path logDirectory;
  private final VsumBuildProperties properties = new VsumBuildProperties();

  @BeforeEach
  void createDirectories() throws IOException {
    projectRoot = Files.createDirectories(directory.resolve("project"));
    logDirectory = directory;
  }

  @Test
  void returnsTheReportOfASuccessfulAnalysis() throws IOException {
    fakeMaven(
        "echo \"$@\" > " + directory.resolve("args.txt"),
        "mkdir -p analysis/target",
        "printf '{\"formatVersion\":1}' > " + REPORT);
    properties.setOffline(true);
    properties.setMavenRepository("/repository");

    ImpactAnalysisResult result =
        runner().analyze(projectRoot, logDirectory, Duration.ofMinutes(5));

    assertArrayEquals(
        "{\"formatVersion\":1}".getBytes(StandardCharsets.UTF_8), result.report().orElseThrow());
    assertTrue(result.warnings().isEmpty());
    String arguments = Files.readString(directory.resolve("args.txt"));
    assertTrue(arguments.contains("-P impact-analysis -pl analysis verify"), arguments);
    assertTrue(arguments.contains("--offline"), arguments);
    assertTrue(arguments.contains("-Dmaven.repo.local=/repository"), arguments);
    assertFalse(arguments.contains("clean"), arguments);
  }

  @Test
  void deletesAReportOfAnEarlierRunBeforeAnalyzing() throws IOException {
    writeReport("{\"stale\":true}");
    fakeMaven("exit 0");

    ImpactAnalysisResult result =
        runner().analyze(projectRoot, logDirectory, Duration.ofMinutes(5));

    assertWarning(result, "The impact analysis ended without writing a report.");
    assertFalse(Files.exists(projectRoot.resolve(REPORT)));
  }

  @Test
  void warnsAboutAnEmptyReport() throws IOException {
    fakeMaven("mkdir -p analysis/target", ": > " + REPORT);

    ImpactAnalysisResult result =
        runner().analyze(projectRoot, logDirectory, Duration.ofMinutes(5));

    assertWarning(result, "The impact analysis ended without writing a report.");
    assertFalse(Files.exists(projectRoot.resolve(REPORT)));
  }

  @Test
  void deletesTheReportOfAFailedAnalysisAndReportsTheAnalysersMessageWithoutPaths()
      throws IOException {
    Path reactions = projectRoot.resolve("consistency/src/main/reactions/p2f.reactions");
    fakeMaven(
        "mkdir -p analysis/target",
        "printf '{\"formatVers' > " + REPORT,
        "echo '" + EXEC_LINE + "'",
        "echo \"Both 'org.eclipse.emf.ecore' and 'org.eclipse.emf.ecore' register a package\"",
        "echo 'The analysis failed: the Reactions have errors:'",
        "echo '  " + reactions + ":1: Utility cannot be resolved to a type.'",
        "echo '  /opt/other/place/Shared.reactions:9: unknown class'",
        "echo '[ERROR] Failed to execute goal exec'",
        "exit 1");

    ImpactAnalysisResult result =
        runner().analyze(projectRoot, logDirectory, Duration.ofMinutes(5));

    assertWarning(
        result,
        "The impact analysis failed: The analysis failed: the Reactions have errors:"
            + " consistency/src/main/reactions/p2f.reactions:1: Utility cannot be resolved to a"
            + " type. Shared.reactions:9: unknown class");
    assertFalse(Files.exists(projectRoot.resolve(REPORT)));
  }

  @Test
  void reportsAnAnalyserThatCannotBeResolved() throws IOException {
    properties.getImpactAnalysis().setVersion("9.9.9");
    fakeMaven(
        "echo '[ERROR] Failed to execute goal on project analysis: Could not resolve dependencies"
            + " for project tools.vitruv:analysis:pom:0.1.0-SNAPSHOT'",
        "exit 1");

    ImpactAnalysisResult result =
        runner().analyze(projectRoot, logDirectory, Duration.ofMinutes(5));

    assertWarning(
        result,
        "The impact analysis could not run because the analyser"
            + " (tools.vitruv:tools.vitruv.dsls.reactions.analysis:9.9.9) is not available in the"
            + " Maven repositories.");
  }

  @Test
  void reportsTheFirstMavenErrorIfTheAnalyserDidNotRun() throws IOException {
    fakeMaven("echo '[ERROR] The project analysis has an invalid POM'", "exit 1");

    ImpactAnalysisResult result =
        runner().analyze(projectRoot, logDirectory, Duration.ofMinutes(5));

    assertWarning(result, "The impact analysis failed: The project analysis has an invalid POM");
  }

  @Test
  void reportsAFailureWithoutOutput() throws IOException {
    fakeMaven("exit 3");

    ImpactAnalysisResult result =
        runner().analyze(projectRoot, logDirectory, Duration.ofMinutes(5));

    assertWarning(result, "The impact analysis failed without a message.");
  }

  @Test
  void stopsTheWholeProcessTreeAndDeletesThePartialReportOnATimeout() throws IOException {
    Path childPid = directory.resolve("child.pid");
    fakeMaven(
        "mkdir -p analysis/target",
        "printf '{\"partial' > " + REPORT,
        "sleep 60 &",
        "echo $! > " + childPid,
        "wait");
    properties.getImpactAnalysis().setTimeout(Duration.ofSeconds(1));

    ImpactAnalysisResult result =
        assertTimeoutPreemptively(
            Duration.ofSeconds(30),
            () -> runner(Duration.ZERO).analyze(projectRoot, logDirectory, Duration.ofMinutes(5)));

    assertWarning(result, "The impact analysis did not finish within 1 second and was stopped.");
    assertFalse(Files.exists(projectRoot.resolve(REPORT)));
    long pid = Long.parseLong(Files.readString(childPid).trim());
    assertFalse(ProcessHandle.of(pid).map(ProcessHandle::isAlive).orElse(false));
  }

  @Test
  void runsNoLongerThanWhatIsLeftOfTheBuildTimeout() throws IOException {
    fakeMaven("sleep 30");

    ImpactAnalysisResult result =
        assertTimeoutPreemptively(
            Duration.ofSeconds(30),
            () -> runner(Duration.ZERO).analyze(projectRoot, logDirectory, Duration.ofSeconds(2)));

    assertWarning(result, "The impact analysis did not finish within 2 seconds and was stopped.");
  }

  @Test
  void skipsTheAnalysisIfTheBuildLeftTooLittleTime() throws IOException {
    Path started = directory.resolve("started");
    fakeMaven("touch " + started);

    ImpactAnalysisResult result =
        runner().analyze(projectRoot, logDirectory, Duration.ofSeconds(5));

    assertWarning(
        result, "The impact analysis was skipped because the build left too little time for it.");
    assertFalse(Files.exists(started));
  }

  @Test
  void skipsTheAnalysisIfItsTimeoutIsTooShort() throws IOException {
    Path started = directory.resolve("started");
    fakeMaven("touch " + started);
    properties.getImpactAnalysis().setTimeout(Duration.ofSeconds(5));

    ImpactAnalysisResult result =
        runner().analyze(projectRoot, logDirectory, Duration.ofMinutes(5));

    assertWarning(
        result, "The impact analysis was skipped because its timeout is shorter than 10 seconds.");
    assertFalse(Files.exists(started));
  }

  @Test
  void warnsIfMavenCannotBeStarted() {
    properties.setMavenCommand(directory.resolve("missing/mvn").toString());

    ImpactAnalysisResult result =
        runner().analyze(projectRoot, logDirectory, Duration.ofMinutes(5));

    assertWarning(result, "The impact analysis could not be started.");
  }

  @Test
  void stopsTheAnalysisWhenTheBuildIsInterrupted() throws Exception {
    Path started = directory.resolve("started");
    fakeMaven("mkdir -p analysis/target", "printf '{' > " + REPORT, "touch " + started, "sleep 60");
    AtomicReference<ImpactAnalysisResult> result = new AtomicReference<>();
    AtomicBoolean interrupted = new AtomicBoolean();
    Thread build =
        new Thread(
            () -> {
              result.set(runner().analyze(projectRoot, logDirectory, Duration.ofMinutes(5)));
              interrupted.set(Thread.currentThread().isInterrupted());
            });

    build.start();
    assertTimeoutPreemptively(
        Duration.ofSeconds(30),
        () -> {
          while (!Files.exists(started)) {
            Thread.sleep(50);
          }
          build.interrupt();
          build.join();
        });

    assertWarning(result.get(), "The impact analysis was interrupted.");
    assertTrue(interrupted.get());
    assertFalse(Files.exists(projectRoot.resolve(REPORT)));
  }

  private ImpactAnalysisRunner runner() {
    return new ImpactAnalysisRunner(properties, new MavenBuildRunner(properties));
  }

  private ImpactAnalysisRunner runner(Duration minimumTime) {
    return new ImpactAnalysisRunner(properties, new MavenBuildRunner(properties), minimumTime);
  }

  private void fakeMaven(String... lines) throws IOException {
    Path fakeMaven = directory.resolve("mvn");
    Files.writeString(fakeMaven, "#!/bin/sh\n" + String.join("\n", lines) + "\n");
    assertTrue(fakeMaven.toFile().setExecutable(true));
    properties.setMavenCommand(fakeMaven.toString());
  }

  private void writeReport(String content) throws IOException {
    Path report = ProjectLayout.impactAnalysisReport(projectRoot);
    Files.createDirectories(report.getParent());
    Files.writeString(report, content);
  }

  private static void assertWarning(ImpactAnalysisResult result, String message) {
    assertTrue(result.report().isEmpty());
    assertEquals(List.of(BuildProblem.of(Source.ANALYSIS, null, message)), result.warnings());
  }
}
