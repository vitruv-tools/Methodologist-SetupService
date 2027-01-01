package tools.vitruv.methodologist.setup.vsum.controller;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import org.springframework.web.multipart.MultipartFile;
import tools.vitruv.methodologist.setup.vsum.service.VsumBuildRequest;

/**
 * The multipart form of a VSUM build, with the same parts as {@code /api/vsum/build}.
 *
 * @param metamodelFiles Ecore metamodels; at least one is required
 * @param reactionFiles Reactions consistency specifications, may be missing
 * @param constraintFiles VitruvOCL constraints, may be missing
 * @param viewFiles NeoJoin view definitions, may be missing
 */
public record VsumUploads(
    @Schema(description = "Ecore metamodel files", requiredMode = Schema.RequiredMode.REQUIRED)
        List<MultipartFile> metamodelFiles,
    @Schema(description = "Reactions files") List<MultipartFile> reactionFiles,
    @Schema(description = "VitruvOCL constraint files") List<MultipartFile> constraintFiles,
    @Schema(description = "NeoJoin view definitions (.nj); each becomes a view type of the VSUM")
        List<MultipartFile> viewFiles) {

  /**
   * Reads and validates the uploads.
   *
   * @return the build request
   */
  public VsumBuildRequest toRequest() {
    return VsumBuildRequest.fromMultipart(
        metamodelFiles, reactionFiles, constraintFiles, viewFiles);
  }
}
