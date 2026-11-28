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

package com.pingcap.ossinsightcoss.controller;

import com.pingcap.ossinsightcoss.dao.COSSDevMonthlyBean;
import com.pingcap.ossinsightcoss.dao.COSSDevMonthlyRepository;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;

/**
 * COSSDevMonthlyController
 *
 * @author Icemap
 * @date 2022/10/29
 */
@RestController
@RequestMapping("/monthly")
public class COSSDevMonthlyController {
    @Autowired
    COSSDevMonthlyRepository cossDevMonthlyRepository;

    @GetMapping("/csv")
    public void getCSV(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = ExportPage.DEFAULT_SIZE) int size,
            HttpServletResponse response) throws IOException {
        var slice = cossDevMonthlyRepository.findAllBy(ExportPage.request(page, size, "githubName", "eventMonth"));
        ExportPage.writeCsv(response, slice, "monthly.csv",
                COSSDevMonthlyBean.getCSVHeader(), COSSDevMonthlyBean::toCSVLine);
    }
}
