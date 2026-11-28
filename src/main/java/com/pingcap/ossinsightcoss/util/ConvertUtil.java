// Copyright 2022 PingCAP, Inc.
//
// Licensed under the Apache License, Version 2.0 (the "License");
// you may not use this file except in compliance with the License.
// You may obtain a copy of the License at
//
//     http://www.apache.org/licenses/LICENSE-2.0
//
// Unless required by applicable law or agreed to in writing, software
// distributed under the License is distributed on an "AS IS" BASIS,
// WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
// See the License for the specific language governing permissions and
// limitations under the License.

package com.pingcap.ossinsightcoss.util;

import com.pingcap.ossinsightcoss.Config;
import com.pingcap.ossinsightcoss.dao.COSSInvestBean;
import jakarta.annotation.PostConstruct;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.ZoneId;
import java.util.Date;
import java.time.LocalDateTime;
import java.time.Year;
import java.time.format.DateTimeFormatter;
import java.time.format.ResolverStyle;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;

@Component
public class ConvertUtil {
    private static final Logger LOG = LoggerFactory.getLogger(ConvertUtil.class);
    private static final List<String> HEADER = List.of("id", "company", "repository", "stage",
            "round_size", "year", "month", "lead_investor", "has_repo", "has_github",
            "github_name", "date", "link");
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss")
            .withResolverStyle(ResolverStyle.STRICT);

    @Autowired
    Config config;

    private List<COSSInvestBean> investments;

    @PostConstruct
    void loadInvestments() {
        try (Reader in = new InputStreamReader(
                new ClassPathResource(config.getTablePath()).getInputStream(), StandardCharsets.UTF_8.newDecoder())) {
            investments = parseDataset(in);
        } catch (IOException | UncheckedIOException e) {
            LOG.error("Funding CSV could not be read. Funding import is disabled.");
        } catch (IllegalArgumentException e) {
            LOG.error("Funding import is disabled. {}", e.getMessage());
        }
    }

    public List<COSSInvestBean> readCOSSInvestBean() {
        if (investments == null) {
            throw new FundingDataUnavailable();
        }
        return investments;
    }

    public static final class FundingDataUnavailable extends IllegalStateException {
        private FundingDataUnavailable() {
            super("Funding data is unavailable");
        }
    }

    static List<COSSInvestBean> parseDataset(Reader in) throws IOException {
        try (CSVParser parser = CSVFormat.RFC4180.parse(in)) {
            Iterator<CSVRecord> rows = parser.iterator();
            if (!rows.hasNext() || !HEADER.equals(rows.next().toList())) {
                throw new IllegalArgumentException("Invalid funding CSV header");
            }
            List<COSSInvestBean> result = new ArrayList<>();
            Set<Integer> ids = new HashSet<>();
            while (rows.hasNext()) {
                CSVRecord row = rows.next();
                COSSInvestBean investment = investment(row);
                if (!ids.add(investment.getId())) {
                    throw new IllegalArgumentException("Duplicate funding ID at record " + row.getRecordNumber());
                }
                result.add(investment);
            }
            if (result.isEmpty()) {
                throw new IllegalArgumentException("Funding CSV has no data records");
            }
            return List.copyOf(result);
        }
    }

    public COSSInvestBean convertFromCSV(String csvLine) throws IOException {
        try (CSVParser parser = CSVFormat.RFC4180.parse(new StringReader(csvLine))) {
            List<CSVRecord> records = parser.getRecords();
            if (records.size() != 1) {
                throw new IllegalArgumentException("Expected one funding record");
            }
            return investment(records.get(0));
        }
    }

    private static COSSInvestBean investment(CSVRecord row) {
        if (row.size() != HEADER.size()) {
            throw new IllegalArgumentException("Wrong column count at funding record " + row.getRecordNumber());
        }
        try {
            COSSInvestBean value = new COSSInvestBean();
            value.setId(Integer.parseInt(row.get(0)));
            value.setCompany(text(row.get(1), 255));
            value.setRepository(text(row.get(2), 255));
            value.setStage(COSSInvestBean.Stage.valueOf(row.get(3)));
            // The database stores DECIMAL(10,2). Bound the source representation before scaling.
            if (!row.get(4).matches("[0-9]{1,8}([.][0-9]{1,2})?")) {
                throw new IllegalArgumentException();
            }
            value.setRoundSize(new BigDecimal(row.get(4)));
            value.setYear(Year.parse(row.get(5)));
            value.setMonth(Integer.parseInt(row.get(6)));
            if (value.getId() < 1 || value.getMonth() < 1 || value.getMonth() > 12
                    || value.getYear().getValue() < 1901 || value.getYear().getValue() > 2155) {
                throw new IllegalArgumentException();
            }
            value.setLeadInvestor(text(row.get(7), 255));
            value.setHasRepo(flag(row.get(8)));
            value.setHasGithub(flag(row.get(9)));
            value.setGithubName(text(row.get(10), 255));
            LocalDateTime date = LocalDateTime.parse(row.get(11), DATE);
            if (date.getYear() < 1000 || date.getYear() > 9999) {
                throw new IllegalArgumentException();
            }
            value.setDate(Date.from(date.atZone(ZoneId.systemDefault()).toInstant()));
            value.setLink(text(row.get(12), 1024));
            return value;
        } catch (IllegalArgumentException | java.time.DateTimeException e) {
            throw new IllegalArgumentException("Invalid field at funding record " + row.getRecordNumber());
        }
    }

    private static String text(String value, int limit) {
        if (value.codePointCount(0, value.length()) > limit) {
            throw new IllegalArgumentException();
        }
        return value;
    }

    private static boolean flag(String value) {
        return switch (value) {
            case "1" -> true;
            case "0" -> false;
            default -> throw new IllegalArgumentException();
        };
    }
}
