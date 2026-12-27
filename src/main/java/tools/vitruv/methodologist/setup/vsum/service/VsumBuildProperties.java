package tools.vitruv.methodologist.setup.vsum.service;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.unit.DataSize;

/** Configuration of the VSUM project generation and Maven build ({@code setup.vsum.*}). */
@Getter
@Setter
@ConfigurationProperties(prefix = "setup.vsum")
public class VsumBuildProperties {

  /** Maven executable used to build the generated project; {@code mvn.cmd} on Windows. */
  private String mavenCommand =
      System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).startsWith("windows")
          ? "mvn.cmd"
          : "mvn";

  /** Additional Maven arguments, e.g. {@code -s settings.xml}. */
  private List<String> mavenArguments = new ArrayList<>();

  /**
   * Local Maven repository of the builds; empty uses Maven's default ({@code ~/.m2/repository}).
   * The Docker image ships a repository with all dependencies of the generated projects.
   */
  private String mavenRepository = "";

  /** Build without network access, using only the local Maven repository. */
  private boolean offline = false;

  /**
   * Retry an offline build online when a dependency is missing from the local repository, e.g.
   * because a version was configured that the Docker image does not contain.
   */
  private boolean onlineFallback = true;

  /** How often a build that failed for infrastructure reasons is retried. */
  private int infrastructureRetries = 1;

  /** {@code MAVEN_OPTS} of the builds, e.g. the heap size; empty inherits the environment. */
  private String mavenOpts = "-Xmx1g";

  /** Minimum free space in the temporary directory needed to start a build. */
  private DataSize minFreeDiskSpace = DataSize.ofGigabytes(1);

  /** Workspaces left over from earlier runs are deleted on startup once they are this old. */
  private Duration workspaceRetention = Duration.ofDays(1);

  /** Warm-up build of a bundled sample project, see {@code VsumBuildWarmup}. */
  private Warmup warmup = new Warmup();

  /** Impact analysis of the reactions after a build, see {@code ImpactAnalysisRunner}. */
  private ImpactAnalysis impactAnalysis = new ImpactAnalysis();

  /** Maximum duration of a single Maven build. */
  private Duration buildTimeout = Duration.ofMinutes(15);

  /** Maximum number of Maven builds running at the same time; further requests wait. */
  private int maxConcurrentBuilds = 2;

  /** Number of trailing Maven output lines included in error responses. */
  private int errorOutputLines = 60;

  /** Keep the workspace of failed builds for debugging instead of deleting it. */
  private boolean keepFailedWorkspaces = false;

  /** Version of the {@code tools.vitruv:parent} build parent. */
  private String parentVersion = "4.0.0";

  // Vitruvius is released per repository, so the artifact groups can have different versions.

  /**
   * Version of the Vitruv-Change artifacts ({@code tools.vitruv.change.*}). It must provide the raw
   * value of UUIDs, which the Vitruv server returns for violating elements.
   */
  private String vitruvChangeVersion = "4.0.2-SNAPSHOT";

  /**
   * Version of the Vitruv framework artifacts ({@code tools.vitruv.framework.*}). It must provide
   * the constraint SPI ({@code tools.vitruv.framework.vsum.constraints}).
   */
  private String vitruvFrameworkVersion = "4.0.2-SNAPSHOT";

  /** Version of the Vitruv-DSLs artifacts ({@code tools.vitruv.dsls.*}, e.g. Reactions). */
  private String vitruvDslsVersion = "4.0.0";

  /**
   * Version of the Vitruv-Server artifacts ({@code tools.vitruv.server.*}). It must provide the
   * constraint endpoints ({@code /vsum/constraints}).
   */
  private String vitruvServerVersion = "4.0.1-SNAPSHOT";

  /**
   * Version of VitruvOCL ({@code tools.vitruv:tools.vitruv.vitruvocl.language} from the
   * VitruviusOCL repository). It has no release yet; pin a timestamped snapshot once one is
   * published, so that builds do not change whenever a new snapshot is published.
   */
  private String vitruvoclVersion = "0.1.0-SNAPSHOT";

  /**
   * Version of NeoJoin for Vitruvius ({@code tools.vitruv:tools.vitruv.neojoin.vitruv.*}), which
   * generates the view types of the view definitions. It has no release yet; pin a timestamped
   * snapshot once one is published, so that builds do not change whenever a new snapshot is
   * published.
   */
  private String neojoinVitruvVersion = "0.1.0-SNAPSHOT";

  /** Version of {@code org.eclipse.emf.common}. */
  private String emfCommonVersion = "2.46.0";

  /** Version of {@code org.eclipse.emf.ecore}. */
  private String emfEcoreVersion = "2.43.0";

  /** Version of JUnit Jupiter used by the generated smoke test. */
  private String junitVersion = "6.1.3";

  /** Version of the maven-assembly-plugin building the executable VSUM jar. */
  private String assemblyPluginVersion = "3.8.0";

  /** Configuration of the warm-up build. */
  @Getter
  @Setter
  public static class Warmup {

    /**
     * Build the sample project after startup; the service reports itself as not ready until the
     * build succeeded.
     */
    private boolean enabled = false;

    /**
     * Exit after the warm-up instead of serving requests, with exit code 0 if it succeeded. Used
     * while building the Docker image to fill its Maven repository.
     */
    private boolean exit = false;
  }

  /**
   * Configuration of the impact analysis, which {@code /api/vsum/artifacts} runs after a successful
   * build. {@code /build} and {@code /jar} never run it.
   */
  @Getter
  @Setter
  public static class ImpactAnalysis {

    /** Run the analysis; when off, {@code /api/vsum/artifacts} returns only the VSUM jar. */
    private boolean enabled = false;

    /**
     * Version of the analyser ({@code tools.vitruv:tools.vitruv.dsls.reactions.analysis}). The
     * Reactions are compiled with {@code vitruv-dsls-version}; the analyser parses them again with
     * its own version in a separate JVM.
     */
    private String version = "4.0.3-SNAPSHOT";

    /**
     * Maximum duration of the analysis. It never runs longer than what is left of {@code
     * build-timeout} after the build, so that a build with its analysis takes no longer than a
     * build did before.
     */
    private Duration timeout = Duration.ofMinutes(2);
  }
}
