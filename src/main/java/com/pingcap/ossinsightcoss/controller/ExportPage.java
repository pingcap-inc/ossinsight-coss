package com.pingcap.ossinsightcoss.controller;

import jakarta.servlet.http.HttpServletResponse;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Slice;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.util.function.Function;

final class ExportPage {
    static final String DEFAULT_SIZE = "500";
    private static final int MAX_SIZE = 1000;

    private ExportPage() {}

    static PageRequest request(int page, int size, String... keys) {
        if (page < 0 || size < 1 || size > MAX_SIZE || (long) page * size > Integer.MAX_VALUE) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid export page or size");
        }
        return PageRequest.of(page, size, Sort.by(keys));
    }

    static void addNextLink(HttpServletResponse response, Slice<?> slice) {
        if (slice.hasNext()) {
            response.setHeader("Link", "<?page=" + ((long) slice.getNumber() + 1)
                    + "&size=" + slice.getSize() + ">; rel=\"next\"");
        }
    }

    static <T> void writeCsv(HttpServletResponse response, Slice<T> slice, String filename,
            String header, Function<T, String> toLine) throws IOException {
        addNextLink(response, slice);
        response.setContentType("application/octet-stream");
        response.setCharacterEncoding("UTF-8");
        response.setHeader("Content-Disposition", "attachment;filename=" + filename);
        var writer = response.getWriter();
        writer.write(header);
        writer.write("\n");
        var rows = slice.iterator();
        while (rows.hasNext()) {
            writer.write(toLine.apply(rows.next()));
            if (rows.hasNext()) {
                writer.write("\n");
            }
        }
    }
}
