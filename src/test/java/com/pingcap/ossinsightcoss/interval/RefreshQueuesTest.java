package com.pingcap.ossinsightcoss.interval;

import com.pingcap.ossinsightcoss.dao.COSSDevMonthlyRepository;
import com.pingcap.ossinsightcoss.dao.COSSInvestBean;
import com.pingcap.ossinsightcoss.dao.COSSInvestRepository;
import com.pingcap.ossinsightcoss.dao.COSSRepoRepository;
import com.pingcap.ossinsightcoss.github.GitHubRepository;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import com.pingcap.ossinsightcoss.util.ConvertUtil;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class RefreshQueuesTest {
    private COSSInvestBean project(String name, Boolean hasGithub, Boolean hasRepo) {
        COSSInvestBean value = new COSSInvestBean();
        value.setGithubName(name);
        value.setCompany("Example");
        value.setHasGithub(hasGithub);
        value.setHasRepo(hasRepo);
        return value;
    }

    @Test
    void monthlyConsumerTakesOnlyMonthlyWork() {
        DevBuilder builder = new DevBuilder();
        builder.cossDevMonthlyRepository = mock(COSSDevMonthlyRepository.class);
        COSSInvestBean daily = project("fixture/daily", true, true);
        builder.refreshDevDailyStack.push(daily);
        builder.refreshDevMonthlyStack.push(project("fixture/monthly", true, true));
        builder.pickOneDevMonthlyDataTask();
        verify(builder.cossDevMonthlyRepository).transferLatest12MonthsCOSSDevMonthlyBeanByRepoName("fixture/monthly");
        assertTrue(builder.refreshDevMonthlyStack.empty());
        assertSame(daily, builder.refreshDevDailyStack.peek());
    }

    @Test
    void partiallyConfiguredProjectsAreExcludedFromRefresh() {
        COSSInvestRepository investments = mock(COSSInvestRepository.class);
        COSSInvestBean accepted = project("fixture/configured", true, true);
        when(investments.findAll()).thenAnswer(call -> new ArrayList<>(List.of(
                project("fixture/missing-source", null, true),
                project("fixture/missing-repo", true, null),
                project("fixture/disabled", false, true), accepted)));

        DevBuilder dailyAndMonthly = new DevBuilder();
        dailyAndMonthly.cossInvestRepository = investments;
        assertEquals(List.of(accepted), dailyAndMonthly.getRefreshRepoList());
        RepoBuilder repositories = new RepoBuilder();
        repositories.cossInvestRepository = investments;
        repositories.produceRefreshTasks();
        assertEquals(List.of("fixture/configured"), repositories.refreshRepoNameStack);
        TotalBuilder totals = new TotalBuilder();
        totals.cossInvestRepository = investments;
        totals.produceRefreshTasks();
        assertEquals(List.of("fixture/configured"), totals.refreshRepoNameStack);
    }

    @Test
    void concurrentReadersUseIndependentDateParsers() throws Exception {
        ConvertUtil converter = new ConvertUtil();
        String row = String.join("\",\"", "1", "fixture", "https://example.test", "Seed", "9", "2024", "6",
                "fixture", "1", "1", "fixture/repo", "2024-06-01 12:34:56", "https://example.test/detail");
        String quoted = "\"" + row + "\"";
        var expected = converter.convertFromCSV(quoted).getDate();
        var executor = Executors.newFixedThreadPool(4);
        try {
            List<Callable<java.util.Date>> reads = new ArrayList<>();
            for (int i = 0; i < 100; i++) reads.add(() -> converter.convertFromCSV(quoted).getDate());
            for (Future<java.util.Date> read : executor.invokeAll(reads)) assertEquals(expected, read.get());
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void unavailableRepositoryIsNotSaved() throws Exception {
        RepoBuilder builder = new RepoBuilder();
        builder.gitHubRepository = mock(GitHubRepository.class);
        builder.cossRepoRepository = mock(COSSRepoRepository.class);
        builder.refreshRepoNameStack.push("fixture/unavailable");
        builder.consumeRefreshTask();
        verify(builder.gitHubRepository).get("fixture/unavailable");
        verifyNoInteractions(builder.cossRepoRepository);
    }
}
