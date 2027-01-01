package tools.vitruv.methodologist.setup.vsum.service.build;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import tools.vitruv.methodologist.setup.vsum.service.VsumBuildProperties;
import tools.vitruv.methodologist.setup.vsum.service.project.ProjectLayout;

/**
 * Runs the impact analysis of the reactions on a successfully built project, as a second Maven call
 * that only builds the analysis module ({@code -P impact-analysis -pl analysis verify}).
 *
 * <p>The analysis never fails the build: whatever goes wrong, the result has a warning instead of a
 * report. A report is only used if the call ended by itself with success, because the analyser
 * writes it directly to its file, so a run that failed or was stopped can leave an incomplete one.
 * The report is passed on without being read.
 */
@Slf4j
@Service
public class ImpactAnalysisRunner {

  /** Name of the log of the analysis call, in the log directory of the build. */
  static final String LOG_FILE = "impact-analysis.log";

  /** The analysis is skipped if less than this is left of the build timeout. */
  static final Duration MINIMUM_TIME = Duration.ofSeconds(10);

  private static final Duration TERMINATION_WAIT = Duration.ofSeconds(10);
  private static final int MESSAGE_LINES = 3;
  private static final String ANALYSER = "tools.vitruv:tools.vitruv.dsls.reactions.analysis:%s";
  private static final List<String> UNRESOLVED_MARKERS =
      List.of(
          "Could not resolve dependencies",
          "Could not find artifact",
          "Could not transfer artifact");
  private static final Pattern EXEC_START = Pattern.compile("--- exec:\\S+ \\(impact-analysis\\)");

  /** An absolute Unix path with a directory; only its last segment is kept in messages. */
  private static final Pattern ABSOLUTE_PATH =
      Pattern.compile("(?<![\\w.])/[^\\s:'\"]*/([^/\\s:'\"]+)");

  private static final String ERROR_PREFIX = "[ERROR] ";

  private final VsumBuildProperties properties;
  private final MavenBuildRunner mavenBuildRunner;
  private final Duration minimumTime;

  /**
   * Creates the runner.
   *
   * @param properties build configuration
   * @param mavenBuildRunner provides the Maven command line of the builds
   */
  @Autowired
  public ImpactAnalysisRunner(VsumBuildProperties properties, MavenBuildRunner mavenBuildRunner) {
    this(properties, mavenBuildRunner, MINIMUM_TIME);
  }

  /**
   * Creates the runner with another minimum time, for tests with short timeouts.
   *
   * @param properties build configuration
   * @param mavenBuildRunner provides the Maven command line of the builds
   * @param minimumTime the analysis is skipped if less than this is left of the build timeout
   */
  ImpactAnalysisRunner(
      VsumBuildProperties properties, MavenBuildRunner mavenBuildRunner, Duration minimumTime) {
    this.properties = properties;
    this.mavenBuildRunner = mavenBuildRunner;
    this.minimumTime = minimumTime;
  }

  /**
   * Runs the analysis on a project whose normal build succeeded. It is not retried, and on a
   * timeout the whole process tree is stopped.
   *
   * @param projectRoot root of the built project, generated with the analysis module
   * @param logDirectory directory receiving the log; must be outside the project
   * @param remainingTime what is left of the build timeout; the analysis does not run longer
   * @return the report, or a warning why there is none
   */
  public ImpactAnalysisResult analyze(Path projectRoot, Path logDirectory, Duration remainingTime) {
    Path report = ProjectLayout.impactAnalysisReport(projectRoot);
    delete(report);
    Duration configured = properties.getImpactAnalysis().getTimeout();
    if (configured.compareTo(minimumTime) < 0) {
      log.warn("Skipping the impact analysis: its timeout {} is below {}", configured, minimumTime);
      return ImpactAnalysisResult.warning(
          "The impact analysis was skipped because its timeout is shorter than "
              + describe(minimumTime)
              + ".");
    }
    Duration timeout = shorter(configured, remainingTime);
    if (timeout.compareTo(minimumTime) < 0) {
      log.warn("Skipping the impact analysis: only {} of the build timeout is left", timeout);
      return ImpactAnalysisResult.warning(
          "The impact analysis was skipped because the build left too little time for it.");
    }

    Path logFile = logDirectory.resolve(LOG_FILE);
    List<String> command =
        mavenBuildRunner.command(
            properties.isOffline(),
            List.of(
                "-P",
                ProjectLayout.IMPACT_ANALYSIS_PROFILE,
                "-pl",
                ProjectLayout.ANALYSIS_MODULE,
                "verify"));
    log.info("Running the impact analysis in {}: {}", projectRoot, String.join(" ", command));
    Process process;
    try {
      process = mavenBuildRunner.processBuilder(command, projectRoot, logFile).start();
    } catch (IOException e) {
      log.warn("Could not start the impact analysis: {}", e.getMessage());
      return ImpactAnalysisResult.warning("The impact analysis could not be started.");
    }

    try {
      if (!finishedWithin(process, timeout)) {
        delete(report);
        log.warn("The impact analysis did not finish within {}; log: {}", timeout, logFile);
        return ImpactAnalysisResult.warning(
            "The impact analysis did not finish within " + describe(timeout) + " and was stopped.");
      }
    } catch (InterruptedException e) {
      MavenBuildRunner.destroy(process);
      delete(report);
      Thread.currentThread().interrupt();
      return ImpactAnalysisResult.warning("The impact analysis was interrupted.");
    }

    if (process.exitValue() != 0) {
      delete(report);
      log.warn("The impact analysis failed (exit code {}); log: {}", process.exitValue(), logFile);
      return ImpactAnalysisResult.warning(
          failure(MavenBuildRunner.readLog(logFile), projectRoot, logDirectory));
    }
    return readReport(report, logFile);
  }

  /** Waits for the process; stops its whole tree and returns false if it takes too long. */
  private static boolean finishedWithin(Process process, Duration timeout)
      throws InterruptedException {
    if (process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS)) {
      return true;
    }
    MavenBuildRunner.destroy(process);
    // the analyser may still be writing its report; wait until it is gone before deleting it
    process.waitFor(TERMINATION_WAIT.toMillis(), TimeUnit.MILLISECONDS);
    return false;
  }

  private static ImpactAnalysisResult readReport(Path report, Path logFile) {
    try {
      if (Files.isRegularFile(report) && Files.size(report) > 0) {
        return ImpactAnalysisResult.of(Files.readAllBytes(report));
      }
    } catch (IOException e) {
      log.warn("Could not read the impact analysis report {}: {}", report, e.getMessage());
    }
    delete(report);
    log.warn("The impact analysis ended without a report; log: {}", logFile);
    return ImpactAnalysisResult.warning("The impact analysis ended without writing a report.");
  }

  /** A short message about a failed analysis call, without paths of the server. */
  String failure(List<String> output, Path projectRoot, Path logDirectory) {
    if (output.stream().anyMatch(line -> UNRESOLVED_MARKERS.stream().anyMatch(line::contains))) {
      return "The impact analysis could not run because the analyser ("
          + String.format(ANALYSER, properties.getImpactAnalysis().getVersion())
          + ") is not available in the Maven repositories.";
    }
    List<String> details = analyserOutput(output);
    if (details.isEmpty()) {
      details = firstError(output);
    }
    if (details.isEmpty()) {
      return "The impact analysis failed without a message.";
    }
    return "The impact analysis failed: "
        + withoutPaths(String.join(" ", details), projectRoot, logDirectory);
  }

  /** The first lines the analyser printed, which follow Maven's line of the exec goal. */
  private static List<String> analyserOutput(List<String> output) {
    List<String> lines = new ArrayList<>();
    boolean inExec = false;
    for (String line : output) {
      if (EXEC_START.matcher(line).find()) {
        inExec = true;
      } else if (inExec && line.startsWith("[")) {
        break;
      } else if (inExec && isMessage(line) && lines.size() < MESSAGE_LINES) {
        lines.add(line.trim());
      }
    }
    return lines;
  }

  /** Lines of EMF's package registry and of logging setup say nothing about the failure. */
  private static boolean isMessage(String line) {
    String trimmed = line.trim();
    return !trimmed.isEmpty() && !trimmed.startsWith("Both '") && !trimmed.startsWith("SLF4J");
  }

  private static List<String> firstError(List<String> output) {
    return output.stream()
        .filter(line -> line.startsWith(ERROR_PREFIX) && line.length() > ERROR_PREFIX.length())
        .map(line -> line.substring(ERROR_PREFIX.length()).trim())
        .limit(1)
        .toList();
  }

  private String withoutPaths(String message, Path projectRoot, Path logDirectory) {
    String result = message;
    for (Path directory : List.of(projectRoot, logDirectory)) {
      result = result.replace(directory.toAbsolutePath() + "/", "");
    }
    Matcher matcher = ABSOLUTE_PATH.matcher(result);
    return matcher.replaceAll(match -> Matcher.quoteReplacement(match.group(1)));
  }

  private static Duration shorter(Duration first, Duration second) {
    return first.compareTo(second) <= 0 ? first : second;
  }

  private static String describe(Duration duration) {
    long seconds = Math.max(1, duration.toSeconds());
    if (seconds % 60 == 0) {
      long minutes = seconds / 60;
      return minutes == 1 ? "1 minute" : minutes + " minutes";
    }
    return seconds == 1 ? "1 second" : seconds + " seconds";
  }

  private static void delete(Path report) {
    try {
      Files.deleteIfExists(report);
    } catch (IOException e) {
      log.warn("Could not delete the impact analysis report {}: {}", report, e.getMessage());
    }
  }
}
