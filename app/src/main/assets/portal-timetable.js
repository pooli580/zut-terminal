(() => {
    const rows = [];
    const labels = [];
    const seenTables = new Set();
    const compact = value => String(value || "").replace(/\u00a0/g, " ").trim();
    const text = element => compact(element?.innerText || element?.textContent);
    const field = (element, key) => compact(element?.getAttribute("data-" + key));
    const datePattern = /\b20\d{6}\b|(?<![\d:：])(?:20\d{2}\s*[-/.年]\s*)?\d{1,2}\s*[-/.月]\s*\d{1,2}(?![\d:：])日?/;
    const weekdayPattern = /(?:星期|周|礼拜)\s*[一二三四五六日天1-7]|^(?:[一二三四五六日天]|Mon(?:day)?|Tue(?:sday)?|Wed(?:nesday)?|Thu(?:rsday)?|Fri(?:day)?|Sat(?:urday)?|Sun(?:day)?)\.?$/i;
    const tableKinds = [
        [/^(课程名称|课程名|课程)$|课程名称[（(]/, "title"],
        [/教室|上课地点|教学地点|场地/, "room"],
        [/日期/, "date"], [/时间/, "time"], [/星期|周几/, "weekday"],
        [/周次|周数|上课周/, "weeks"], [/节次|节序/, "period"]
    ];
    const weekPart = "(?:第\\s*)?\\d{1,2}(?:\\s*[-–—~～至]\\s*\\d{1,2})?\\s*周(?:\\s*\\([单双](?:周)?\\))?";
    const cardPattern = new RegExp("(" + weekPart + "(?:\\s*[,、;]\\s*" + weekPart + ")*)"
        + "\\s*[,、;\\s]+((?:星期|周|礼拜)\\s*[一二三四五六日天1-7])"
        + "\\s*[,、;\\s]+(第?\\s*\\d{1,2}(?:\\s*[-–—~～至]\\s*\\d{1,2})?\\s*节)", "g");

    function range(value) {
        return value.match(/\d{1,2}[:：]\d{2}\s*[-－—–~～至]+\s*\d{1,2}[:：]\d{2}/)?.[0] || "";
    }

    function dateIn(value) {
        return compact(value).normalize("NFKC").match(datePattern)?.[0] || "";
    }

    function weekdayIn(value) {
        return compact(value).normalize("NFKC").split(/\n/).map(compact)
            .map(line => line.match(weekdayPattern)?.[0]).find(Boolean) || "";
    }

    function headerDay(cell) {
        const descriptors = [field(cell, "date"), field(cell, "day-date"), text(cell),
            cell?.getAttribute("aria-label"), cell?.getAttribute("title")];
        return {
            weekday: descriptors.map(weekdayIn).find(Boolean) || "",
            date: descriptors.map(dateIn).find(Boolean) || ""
        };
    }

    function courseCards(cell, limit = 500) {
        const cards = [];
        const complete = [];
        const possibleCards = [cell, ...Array.from(cell.querySelectorAll("*")).slice(0, limit)];
        for (const element of possibleCards) {
            const value = text(element).normalize("NFKC");
            if (!value || value.length > 360) continue;
            const entries = [...value.matchAll(cardPattern)];
            if (entries.length !== 1) continue;
            const entry = entries[0];
            const before = value.slice(0, entry.index).trim();
            const caption = before.match(/^([^\[]+?)\[\s*\d{1,3}\s*\]/);
            if (!caption) continue;
            let title = caption[1].replace(/\s+/g, " ").trim()
                .replace(/^[A-Z]{1,6}[0-9]{4,}\s*[-–—]?\s*/, "").trim();
            // The laboratory badge may be represented by a separate line.
            title = title.replace(/^实\s+/, "");
            const lab = before.slice(caption[0].length).split("\n").map(compact).find(line => /^(?:实验|实训).{1,45}/.test(line));
            if (lab && !title.includes(lab)) title += " · " + lab;
            const room = value.slice(entry.index + entry[0].length).replace(/^[,、;\s]+/, "").trim()
                .replace(/\n+/g, "").slice(0, 120);
            if (title) complete.push({element, title, room, weeks: entry[1], weekday: entry[2], period: entry[3]});
        }
        for (const card of complete) {
            if (!complete.some(inner => inner.element !== card.element && card.element.contains(inner.element))) {
                cards.push(card);
            }
        }
        return cards;
    }

    function emit(value) {
        if (rows.length < 1200 && value.title && (value.date || value.weekday)) {
            rows.push(Object.fromEntries(Object.entries(value).map(([key, item]) => [key, compact(item).slice(0, 160)])));
        }
    }

    function listing(grid) {
        for (const header of grid.slice(0, 8)) {
            if (header.some(cell => /考试日期|考试时间|考试地点/.test(text(cell)))) continue;
            const names = header.map(cell => {
                const caption = text(cell).replace(/\s/g, "");
                return tableKinds.find(([pattern]) => pattern.test(caption))?.[1];
            });
            if (!names.includes("title") || !names.some(name => name === "date" || name === "weekday")) continue;
            for (const cells of grid.slice(grid.indexOf(header) + 1)) {
                const row = {};
                names.forEach((kind, index) => { if (kind) row[kind] = text(cells[index]); });
                const originalWeekday = row.weekday;
                row.weekday = weekdayIn(originalWeekday) || weekdayIn(row.date) || originalWeekday;
                row.date = dateIn(row.date) || dateIn(originalWeekday) || dateIn(row.time);
                emit(row);
            }
            return true;
        }
        return false;
    }

    function timetable(grid) {
        for (const [index, header] of grid.slice(0, 8).entries()) {
            const days = header.map(headerDay);
            if (days.filter(item => item.weekday || item.date).length < 5) continue;
            const following = grid[index + 1];
            const extra = following?.map(headerDay);
            const extraHeader = extra?.filter(day => day.weekday || day.date).length >= 5
                && following.filter((cell, col) => extra[col]?.weekday || extra[col]?.date).every(cell =>
                    cell.tagName === "TH" || !cell.querySelector("[data-course-name], .kbcontent, .course-item, .kb-item, .timetable-course")
                    && text(cell).length <= 24);
            if (extraHeader) {
                days.forEach((day, col) => {
                    day.weekday ||= extra[col]?.weekday || "";
                    day.date ||= extra[col]?.date || "";
                });
            }
            const readCells = new Set();
            for (const cells of grid.slice(index + (extraHeader ? 2 : 1))) {
                const rowHeader = text(cells[0]);
                const period = rowHeader.match(/第?[一二三四五12345]\s*大节/)?.[0] || "";
                days.forEach((day, index) => {
                    const cell = cells[index];
                    if (!cell || !day.weekday && !day.date) return;
                    if (readCells.has(cell)) return;
                    readCells.add(cell);
                    const cards = courseCards(cell);
                    if (cards.length > 0) {
                        for (const {element, ...card} of cards) {
                            emit({...card, date: day.date, time: range(text(element)) || range(rowHeader)});
                        }
                        return;
                    }
                    const elements = [...cell.querySelectorAll("[data-course-name], .kbcontent, .course-item, .kb-item, .timetable-course")];
                    for (const item of elements.length ? elements.filter(el => !elements.some(other => other !== el && other.contains(el))) : [cell]) {
                        const value = text(item);
                        const lines = value.split(/\n+/).map(compact).filter(Boolean);
                        const title = field(item, "course-name") || text(item.querySelector(".course-name, .kcmc, [data-field='KCM']"))
                            || lines.find(line => !/(?:教师|教室|周次|星期|节次|地点)[:：]|^\d|^第[一二三四五]/.test(line));
                        const weeks = field(item, "weeks") || lines.find(line => /\d+(?:\s*[-－—~～、,，]\s*\d+)*\s*周/.test(line));
                        const room = field(item, "room") || text(item.querySelector(".course-location, .classroom, .croom"))
                            || lines.find(line => /^(?:地点|教室|场地)[:：]/.test(line))?.replace(/^[^:：]+[:：]\s*/, "");
                        const time = field(item, "time") || range(value) || range(rowHeader);
                        if (title && (elements.length || field(item, "course-name") || weeks || room || range(value))) {
                            emit({ ...day, title, room, weeks, time, period: field(item, "period") || period });
                        }
                    }
                });
            }
            return;
        }
    }

    function tableGrid(table) {
        const grid = [];
        [...table.rows].slice(0, 1500).forEach((tr, y) => {
            grid[y] ||= [];
            let x = 0;
            for (const cell of tr.cells) {
                while (grid[y][x]) x++;
                const width = Math.min(cell.colSpan || 1, 20);
                const height = Math.min(cell.rowSpan || 1, 40);
                for (let offset = 0; offset < height; offset++) {
                    grid[y + offset] ||= [];
                    for (let col = x; col < x + width; col++) grid[y + offset][col] = cell;
                }
                x += width;
            }
        });
        return grid;
    }

    function scan(doc, depth) {
        if (depth > 2) return;
        const titles = [];
        for (const element of [...doc.querySelectorAll("h1,h2,h3,caption,[role='heading'],select option:checked,.ant-select-selection-item,[data-current-week],[data-semester],[data-week-start],[class*='week-number'],[class*='week-title']")].slice(0, 80)) {
            const week = field(element, "current-week") || (/week|周次/i.test(element.parentElement?.id || "") ? field(element, "week") || text(element) : "");
            const weekStart = field(element, "week-start");
            const value = (week && /^\d{1,2}$/.test(week) ? "第" + week + "周" : week)
                || (weekStart ? "本周开始:" + weekStart : field(element, "semester") || text(element));
            if (value.length <= 100 && /课表|学期|学年|校区|周|20\d\d/.test(value)) titles.push(value.replace(/\s+/g, " "));
        }
        const dataRows = [...doc.querySelectorAll("[data-course-name][data-date],[data-course-name][data-weekday]")].slice(0, 1200);
        for (const element of [...doc.querySelectorAll("span, label, h1, h2, h3, button")].slice(0, 550)) {
            const value = text(element).normalize("NFKC");
            if (value.length <= 75 && /课表查看|20\d{2}\s*[-–—]\s*20\d{2}\s*学年.{0,10}学期/.test(value)) titles.push(value);
        }
        const scheduleView = /课表/.test([doc.title, ...titles].join(" ")) ||
            /(?:wdkb|xskcb|timetable)(?:\/|[.?&#=-]|$)/i.test(doc.location?.href || "") || dataRows.length > 0;
        if (scheduleView) {
            labels.push(...titles);
            const before = rows.length;
            for (const element of dataRows) {
                if (!element.getClientRects().length) continue;
                emit({title: field(element, "course-name"), date: field(element, "date"), weekday: field(element, "weekday"),
                    time: field(element, "time") || range(text(element)), room: field(element, "room"),
                    weeks: field(element, "weeks"), period: field(element, "period")});
            }
            for (const table of [...doc.querySelectorAll("table")].slice(0, 30)) {
                if (!table.getClientRects().length || seenTables.has(table)) continue;
                seenTables.add(table);
                const grid = tableGrid(table);
                if (!listing(grid)) timetable(grid);
            }
            if (rows.length === before && doc.body && /课表查看|我的课表/.test([doc.title, ...titles].join(" "))) {
                for (const {element, ...card} of courseCards(doc.body, 5000)) {
                    if (element.getClientRects().length) emit({...card, time: range(text(element))});
                }
            }
        }
        for (const frame of [...doc.querySelectorAll("iframe")].slice(0, 6)) {
            if (frame.getClientRects().length && frame.contentDocument) scan(frame.contentDocument, depth + 1);
        }
    }
    scan(document, 0);
    return JSON.stringify({rows, scope: [...new Set(labels)].slice(0, 24).join(" ")});
})()
