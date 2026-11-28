package com.pingcap.ossinsightcoss.controller;

import com.pingcap.ossinsightcoss.dao.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.SliceImpl;
import org.springframework.data.domain.Sort;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.security.MessageDigest;
import java.util.Base64;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class ExportPageTest {
    private final COSSInvestRepository investments = mock(COSSInvestRepository.class);
    private final COSSDevDailyRepository days = mock(COSSDevDailyRepository.class);
    private final COSSDevMonthlyRepository months = mock(COSSDevMonthlyRepository.class);
    private MockMvc mvc;

    @BeforeEach
    void setup() {
        var json = new COSSController();
        json.cossInvestRepository = investments;
        var daily = new COSSDevDailyController();
        daily.cossDevDailyRepository = days;
        var monthly = new COSSDevMonthlyController();
        monthly.cossDevMonthlyRepository = months;
        mvc = MockMvcBuilders.standaloneSetup(json, daily, monthly).addFilters(new TransportHeaders()).build();
    }

    @Test
    void jsonPreservesArrayAndLinksToNextPage() throws Exception {
        var request = PageRequest.of(0, 500, Sort.by("id"));
        var row = new COSSInvestBean();
        row.setId(9);
        when(investments.findAllBy(request)).thenReturn(new SliceImpl<>(List.of(row), request, true));
        mvc.perform(get("/coss/all")).andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(9))
                .andExpect(header().string("Link", "<?page=1&size=500>; rel=\"next\""));
        verify(investments).findAllBy(request);
        verifyNoMoreInteractions(investments);
    }

    @Test
    void csvPagesKeepHeaderAndUseBothKeyFields() throws Exception {
        var dayRequest = PageRequest.of(1, 2, Sort.by("githubName", "eventDay"));
        var row = new COSSDevDailyBean();
        row.setGithubName("fixture/project");
        when(days.findAllBy(dayRequest)).thenReturn(new SliceImpl<>(List.of(row), dayRequest, true));
        mvc.perform(get("/daily/csv?page=1&size=2")).andExpect(status().isOk())
                .andExpect(header().string("Link", "<?page=2&size=2>; rel=\"next\""))
                .andExpect(content().string(COSSDevDailyBean.getCSVHeader() + "\n" + row.toCSVLine()));
        var monthRequest = PageRequest.of(0, 1000, Sort.by("githubName", "eventMonth"));
        when(months.findAllBy(monthRequest)).thenReturn(new SliceImpl<>(List.of(), monthRequest, false));
        mvc.perform(get("/monthly/csv?size=1000")).andExpect(status().isOk())
                .andExpect(header().doesNotExist("Link"))
                .andExpect(content().string(COSSDevMonthlyBean.getCSVHeader() + "\n"));
        verify(days).findAllBy(dayRequest);
        verify(months).findAllBy(monthRequest);
        verifyNoMoreInteractions(days, months);
    }

    @Test
    void digestsCoverTheExactBytesOfEachExportAndHstsRequiresTls() throws Exception {
        var request = PageRequest.of(0, 500, Sort.by("id"));
        var row = new COSSInvestBean();
        row.setId(1);
        row.setCompany("Société");
        when(investments.findAllBy(request)).thenReturn(new SliceImpl<>(List.of(row), request, false));
        when(days.findAllBy(any())).thenReturn(new SliceImpl<>(List.of()));
        when(months.findAllBy(any())).thenReturn(new SliceImpl<>(List.of()));
        for (String path : List.of("/coss/all", "/daily/csv", "/monthly/csv")) {
            var response = mvc.perform(get(path).secure(true)).andExpect(status().isOk())
                    .andExpect(header().string("Strict-Transport-Security", "max-age=31536000"))
                    .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                    .andReturn().getResponse();
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(response.getContentAsByteArray());
            assertEquals("sha-256=:" + Base64.getEncoder().encodeToString(digest) + ":",
                    response.getHeader("Content-Digest"));
            if (path.endsWith("/csv")) {
                assertEquals("text/csv;charset=UTF-8", response.getContentType());
            }
        }
        mvc.perform(get("/coss/all").header("X-Forwarded-Proto", "https"))
                .andExpect(header().doesNotExist("Strict-Transport-Security"));
    }

    @Test
    void invalidRequestsNeverReachTheRepository() throws Exception {
        for (String path : List.of("/coss/all", "/daily/csv", "/monthly/csv")) {
            for (String query : List.of("?size=0", "?size=1001", "?page=-1", "?page=2147483647&size=2")) {
                mvc.perform(get(path + query)).andExpect(status().isBadRequest());
            }
        }
        verifyNoInteractions(investments, days, months);
    }
}
