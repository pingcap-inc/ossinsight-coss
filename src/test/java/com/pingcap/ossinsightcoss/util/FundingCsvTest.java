package com.pingcap.ossinsightcoss.util;

import com.pingcap.ossinsightcoss.Config;
import com.pingcap.ossinsightcoss.dao.COSSInvestBean;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.core.io.ClassPathResource;

import java.io.InputStreamReader;
import java.io.Reader;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.*;

class FundingCsvTest {
    static final String HEADER = "id,company,repository,stage,round_size,year,month,lead_investor,has_repo,has_github,github_name,date,link\n";
    static final String ROW = "1,Company,,Seed,1.50,2021,6,Investor,0,0,,2021-06-01 00:00:00,";

    @Test
    void validatePackagedDataset() throws Exception {
        try (Reader input = new InputStreamReader(new ClassPathResource("data/coss_invest.csv")
                .getInputStream(), StandardCharsets.UTF_8.newDecoder())) {
            assertThat(ConvertUtil.parseDataset(input)).isNotEmpty();
        }
    }

    @Test
    void readsQuotedFieldsAndEscapedQuotesAcrossPhysicalLines() throws Exception {
        String quoted = ROW.replace("Company", "\"Acme, \"\"Global\"\"\r\nPartners\"");
        List<COSSInvestBean> records = ConvertUtil.parseDataset(new StringReader(HEADER + quoted + "\r\n"));
        assertThat(records).singleElement().satisfies(row -> {
            assertThat(row.getCompany()).isEqualTo("Acme, \"Global\"\r\nPartners");
            assertThat(row.getRoundSize()).isEqualByComparingTo("1.50");
            assertThat(row.getLink()).isEmpty();
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"2021-02-30 00:00:00", "2021-06-01 00:00:00suffix", "01/06/2021", ""})
    void rejectsInvalidDates(String date) {
        assertInvalid(HEADER + ROW.replace("2021-06-01 00:00:00", date));
    }

    @Test
    void rejectsWrongHeaderEmptyFileShortRowsAndDuplicateIds() {
        assertInvalid("");
        assertInvalid(HEADER);
        assertInvalid(HEADER.replace("company,repository", "repository,company") + ROW);
        assertInvalid(HEADER + ROW + "\n2,short\n");
        assertInvalid(HEADER + ROW + "\n" + ROW);
        assertThatThrownBy(() -> ConvertUtil.parseDataset(new StringReader(HEADER + "1,\"unfinished")))
                .isInstanceOf(UncheckedIOException.class);
    }

    @Test
    void rejectsOutOfSchemaValues() {
        for (String row : List.of(ROW.replace("Seed", "unknown"), ROW.replace("1.50", "123456789.01"),
                ROW.replace("1.50", "1.001"), ROW.replace(",6,", ",13,"), ROW.replace(",0,0,", ",2,0,"),
                ROW.replace("Company", "x".repeat(256)), ROW.replace("2021,6", "3000,6"),
                ROW.replace("1,Company", "-1,Company"))) {
            assertInvalid(HEADER + row);
        }
    }

    @Test
    void missingClasspathResourceNeverAppearsAsAnEmptySuccessfulImport() {
        ConvertUtil converter = new ConvertUtil();
        converter.config = new Config();
        converter.config.setTablePath("missing-funding-fixture.csv");
        converter.loadInvestments();
        assertThatThrownBy(converter::readCOSSInvestBean)
                .isInstanceOf(ConvertUtil.FundingDataUnavailable.class);
    }

    private static void assertInvalid(String csv) {
        assertThatThrownBy(() -> ConvertUtil.parseDataset(new StringReader(csv)))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
