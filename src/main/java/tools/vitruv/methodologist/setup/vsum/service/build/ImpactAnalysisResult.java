package tools.vitruv.methodologist.setup.vsum.service.build;

import java.util.List;
import java.util.Optional;
import tools.vitruv.methodologist.setup.vsum.service.problem.BuildProblem;
import tools.vitruv.methodologist.setup.vsum.service.problem.BuildProblem.Source;

/**
 * What the impact analysis after a build produced: its report, which the service passes on without
 * reading it, or warnings that say why there is none.
 */
public final class ImpactAnalysisResult {

  private static final ImpactAnalysisResult NOT_RUN = new ImpactAnalysisResult(null, List.of());

  private final byte[] report;
  private final List<BuildProblem> warnings;

  private ImpactAnalysisResult(byte[] report, List<BuildProblem> warnings) {
    this.report = report == null ? null : report.clone();
    this.warnings = List.copyOf(warnings);
  }

  /**
   * Returns the result of a build without the analysis.
   *
   * @return a result without report and warnings
   */
  public static ImpactAnalysisResult notRun() {
    return NOT_RUN;
  }

  /**
   * Returns the result of an analysis that wrote a report.
   *
   * @param report the report as written by the analyser
   * @return the result
   */
  public static ImpactAnalysisResult of(byte[] report) {
    return new ImpactAnalysisResult(report, List.of());
  }

  /**
   * Returns the result of an analysis that produced no report.
   *
   * @param message why there is no report, without paths of the server
   * @return the result
   */
  public static ImpactAnalysisResult warning(String message) {
    return new ImpactAnalysisResult(null, List.of(BuildProblem.of(Source.ANALYSIS, null, message)));
  }

  /**
   * Returns the report.
   *
   * @return a copy of the report, or nothing if there is none
   */
  public Optional<byte[]> report() {
    return Optional.ofNullable(report).map(byte[]::clone);
  }

  /**
   * Returns the warnings.
   *
   * @return why there is no report; empty if there is one or the analysis did not run
   */
  public List<BuildProblem> warnings() {
    return warnings;
  }
}
