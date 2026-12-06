package com.masjidapp.timetable;

import com.masjidapp.dto.response.ApiResponse;
import com.masjidapp.exception.GlobalExceptionHandler.ErrorDetails;
import com.masjidapp.exception.GlobalExceptionHandler.ErrorResponse;
import com.masjidapp.exception.GlobalExceptionHandler.Meta;
import com.masjidapp.timetable.TimetableImportService.TimetableImportResult;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;

@RestController
@RequestMapping("/admin/prayer-times/import")
@RequiredArgsConstructor
@Tag(name = "Admin Prayer Times", description = "Endpoints for managing daily prayer times — CRUD operations and bulk import")
@SecurityRequirement(name = "bearerAuth")
public class AdminTimetableImportController {

    private final TimetableImportService importService;

    @Operation(summary = "Timetable CSV template",
            description = "The CSV to fill in: the column names and one example day. Times are 24-hour (13:15) or 12-hour with am/pm.")
    @GetMapping(value = "/template", produces = "text/csv")
    public ResponseEntity<byte[]> template() {
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"prayer-timetable-template.csv\"")
                .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
                .body(TimetableCsv.template().getBytes(StandardCharsets.UTF_8));
    }

    @Operation(summary = "Check a timetable CSV",
            description = "Reads the file and lists every problem by row, and how many days are new or would be overwritten. Saves nothing.")
    @PostMapping(value = "/preview", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ApiResponse<TimetableImportResult>> preview(@RequestParam("file") MultipartFile file)
            throws IOException {
        return ResponseEntity.ok(ApiResponse.success(importService.preview(file.getBytes())));
    }

    @Operation(summary = "Import a timetable CSV",
            description = "Saves every day in the file, overwriting days already saved (past or future), and sends one prayer-updates push. "
                    + "If any row has a problem nothing is saved and the answer is 400 with the problems in error.details.problems, "
                    + "unless skipInvalid=true: then the rows with problems are left out, the rest are saved and the problems are listed in the answer.")
    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<?> importFile(
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "skipInvalid", defaultValue = "false") boolean skipInvalid) throws IOException {
        TimetableImportResult result = importService.importFile(file.getBytes(), skipInvalid);
        if (result.saved()) {
            return ResponseEntity.ok(ApiResponse.success(result));
        }
        int count = result.problems().size();
        String message = count == 0 ? "The file has no days to import."
                : count == 1 ? "1 problem in the file. Nothing was saved."
                : count + " problems in the file. Nothing was saved.";
        return ResponseEntity.badRequest().body(ErrorResponse.builder()
                .error(ErrorDetails.builder()
                        .code("TIMETABLE_INVALID")
                        .message(message)
                        .details(Map.of("problems", result.problems()))
                        .build())
                .meta(Meta.now())
                .build());
    }
}
