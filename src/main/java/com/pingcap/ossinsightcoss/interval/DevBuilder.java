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

package com.pingcap.ossinsightcoss.interval;

import com.pingcap.ossinsightcoss.dao.COSSDevDailyRepository;
import com.pingcap.ossinsightcoss.dao.COSSDevMonthlyRepository;
import com.pingcap.ossinsightcoss.dao.COSSInvestBean;
import com.pingcap.ossinsightcoss.dao.COSSInvestRepository;
import com.pingcap.ossinsightcoss.util.ConvertUtil;
import jakarta.annotation.PostConstruct;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.logging.Logger;
import java.util.stream.Collectors;

/**
 * DevDailyBuilder
 *
 * @author Icemap
 * @date 2022/10/24
 */
@Service
public class DevBuilder {
    private static final org.slf4j.Logger AUDIT = LoggerFactory.getLogger("coss.audit");
    Logger logger = Logger.getLogger(DevBuilder.class.getName());

    @Autowired
    COSSDevDailyRepository cossDevDailyRepository;
    @Autowired
    COSSDevMonthlyRepository cossDevMonthlyRepository;
    @Autowired
    COSSInvestRepository cossInvestRepository;
    @Autowired
    ConvertUtil convertUtil;

    Stack<COSSInvestBean> refreshDevDailyStack = new Stack<>();
    Stack<COSSInvestBean> refreshDevMonthlyStack = new Stack<>();

    // refreshRepoNameStack store the first time added repo name
    // Which means we need to refresh the whole repo data
    Stack<String> refreshRepoNameStack = new Stack<>();

    @PostConstruct
    public void buildDevDailyOfRepo() {
        List<COSSInvestBean> investListInCSV;
        try {
            investListInCSV = convertUtil.readCOSSInvestBean();
        } catch (ConvertUtil.FundingDataUnavailable e) {
            return;
        }
        Set<Integer> investIDSetInDatabase = cossInvestRepository.findAll().stream()
                .map(COSSInvestBean::getId).collect(Collectors.toSet());
        List<COSSInvestBean> needAdd = new LinkedList<>();

        for (COSSInvestBean investCSV : investListInCSV) {
            if (!investIDSetInDatabase.contains(investCSV.getId())) {
                needAdd.add(investCSV);
            }
        }
        try {
            cossInvestRepository.saveAll(needAdd);
        } catch (DataAccessException e) {
            AUDIT.warn("event=funding_import outcome=failed attempted={}", needAdd.size());
            throw e;
        }
        // saveAll completes its repository transaction before the startup import returns here.
        // Keep each audit event bounded and include only database identifiers.
        List<Integer> inserted = needAdd.stream().map(COSSInvestBean::getId).toList();
        for (int start = 0; start < inserted.size(); start += 100) {
            AUDIT.info("event=funding_insert outcome=committed ids={}",
                    inserted.subList(start, Math.min(start + 100, inserted.size())));
        }
        Set<String> needTransfer = needAdd.stream()
                .filter(o -> Boolean.TRUE.equals(o.getHasGithub()) && Boolean.TRUE.equals(o.getHasRepo()) &&
                        o.getCompany() != null && !o.getCompany().isEmpty() &&
                        o.getGithubName() != null && !o.getGithubName().isEmpty())
                .map(COSSInvestBean::getGithubName)
                .collect(Collectors.toSet());

        refreshRepoNameStack.addAll(needTransfer);
    }

    @Scheduled(fixedDelay=1, timeUnit=TimeUnit.MINUTES)
    public void pickOneNewRepoNeedToUpdate() {
        if (!refreshRepoNameStack.isEmpty()) {
            String transfer = refreshRepoNameStack.pop();
            cossDevDailyRepository.transferCOSSDevDailyBeanByRepoName(transfer);
            cossDevMonthlyRepository.transferCOSSDevMonthlyBeanByRepoName(transfer);
        }
    }

    /**
     * Daily developers data refresh
     */
    // every day, 01:10 start produce tasks
    @Scheduled(cron = "0 10 1 * * *")
    public void addDevDailyDataTaskToStack() {
        if (refreshDevDailyStack.isEmpty()) {
            refreshDevDailyStack.addAll(getRefreshRepoList());
        }
    }

    // between each task, it will have 30s break.
    @Scheduled(fixedDelay=30, timeUnit=TimeUnit.SECONDS)
    public void pickOneDevDailyDataTask() {
        if (!refreshDevDailyStack.isEmpty()) {
            COSSInvestBean invest = refreshDevDailyStack.pop();
            if (invest != null) {
                logger.info("start transfer daily " + invest.getGithubName());
                cossDevDailyRepository.transferLatest30DaysCOSSDevDailyBeanByRepoName(
                        invest.getGithubName()
                );
            }
        }
    }

    /**
     * Monthly developers data refresh
     */
    // every month 1st and 2nd day, 00:10 start produce tasks
    @Scheduled(cron = "0 10 0 1,2 * *")
    public void addDevMonthlyDataTaskToStack() {
        if (refreshDevMonthlyStack.isEmpty()) {
            refreshDevMonthlyStack.addAll(getRefreshRepoList());
        }
    }

    // between each task, it will have 30s break.
    @Scheduled(fixedDelay=30, timeUnit= TimeUnit.SECONDS)
    public void pickOneDevMonthlyDataTask() {
        if (!refreshDevMonthlyStack.isEmpty()) {
            COSSInvestBean invest = refreshDevMonthlyStack.pop();

            if (invest != null) {
                logger.info("start transfer monthly " + invest.getGithubName());
                cossDevMonthlyRepository.transferLatest12MonthsCOSSDevMonthlyBeanByRepoName(
                        invest.getGithubName()
                );
            }
        }
    }

    public List<COSSInvestBean> getRefreshRepoList() {
        List<COSSInvestBean> refreshList = cossInvestRepository.findAll().stream().filter(
                o -> Boolean.TRUE.equals(o.getHasGithub()) && Boolean.TRUE.equals(o.getHasRepo()) &&
                        o.getCompany() != null && !o.getCompany().isEmpty() &&
                        o.getGithubName() != null && !o.getGithubName().isEmpty()
        ).collect(Collectors.toList());
        // refresh tidb first, we use stack to pop, so let tidb be the last one in list
        refreshList.sort(Comparator.comparing(o -> o.getGithubName().equals("pingcap/tidb")));

        logger.info("refresh list: " + refreshList.stream().map(COSSInvestBean::getGithubName).collect(Collectors.joining(",")));

        return refreshList;
    }
}
