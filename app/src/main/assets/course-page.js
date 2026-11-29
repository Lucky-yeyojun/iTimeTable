(function () {
    var pages = [], blocked = 0, total = 0;
    function visit(w, depth) {
        if (depth > 6 || pages.length >= 32) { blocked++; return; }
        try {
            var html = w.document.documentElement.outerHTML;
            total += html.length;
            if (total > 16 * 1024 * 1024) throw new Error('页面内容过大');
            var records = [];
            ['scheduleList', 'kbList', 'kbxx', 'courseList', 'lessonList', 'activities', 'studentTableVm', 'studentTableVms'].forEach(function (key) {
                try {
                    var value = w[key];
                    if (value && typeof value === 'object') {
                        var serialized = JSON.stringify(value);
                        if (serialized.length < 4 * 1024 * 1024 && total + serialized.length <= 16 * 1024 * 1024) {
                            records.push(JSON.parse(serialized)); total += serialized.length;
                        }
                    }
                } catch (ignored) {}
            });
            pages.push({html: html, records: records});
            for (var i = 0; i < w.frames.length; i++) visit(w.frames[i], depth + 1);
        } catch (ignored) { blocked++; }
    }
    visit(window, 0);
    return JSON.stringify({pages: pages, blockedFrames: blocked});
})()
