(() => {
    'use strict';
    if (document.getElementById('application-controls')?.dataset.serverRendered !== 'true') return;
    const el = id => document.getElementById(id);
    const dialog = el('training-dialog');
    const board = el('training-board');
    const glyphs = { p: '♟', n: '♞', b: '♝', r: '♜', q: '♛', k: '♚' };
    const names = { p: 'пешка', n: 'конь', b: 'слон', r: 'ладья', q: 'ферзь', k: 'король' };
    let exercise, selected, chosen, attempt, requestId, explanation;
    let displayFen, highlight = [], generation = 0, attemptTimer, coachTimer, checking = false, line = [], lineIndex = 0, lineName = '';

    async function api(path, method = 'GET', body) {
        const token = localStorage.getItem('token');
        if (!token) throw new Error('Войдите в приложение для тренировки.');
        const headers = { Authorization: 'Bearer ' + token };
        if (body !== undefined) headers['Content-Type'] = 'application/json';
        const response = await fetch('/api/me/training' + path, { method, headers, body: body === undefined ? undefined : JSON.stringify(body) });
        const data = await response.json().catch(() => ({}));
        if (!response.ok) {
            const error = new Error(data.message || 'Не удалось выполнить запрос.');
            error.status = response.status;
            throw error;
        }
        return data;
    }

    function pieces(fen) {
        const map = new Map();
        fen.split(' ')[0].split('/').forEach((rank, row) => {
            let file = 0;
            for (const piece of rank) {
                if (/[1-8]/.test(piece)) file += Number(piece);
                else { map.set('abcdefgh'[file] + (8 - row), piece); file++; }
            }
        });
        return map;
    }

    function renderBoard() {
        if (!exercise) return;
        const map = pieces(displayFen);
        const files = exercise.playerColor === 'BLACK' ? 'hgfedcba' : 'abcdefgh';
        const ranks = exercise.playerColor === 'BLACK' ? [1, 2, 3, 4, 5, 6, 7, 8] : [8, 7, 6, 5, 4, 3, 2, 1];
        const targets = new Set(selected ? exercise.legalMoves.filter(move => move.startsWith(selected)).map(move => move.slice(2, 4)) : []);
        board.replaceChildren();
        for (const rank of ranks) for (const file of files) {
            const square = file + rank;
            const piece = map.get(square);
            const control = document.createElement('button');
            control.type = 'button';
            control.className = 'training-square' + (('abcdefgh'.indexOf(file) + rank) % 2 === 1 ? ' dark' : '');
            control.dataset.square = square;
            control.setAttribute('aria-label', square + (piece ? ': ' + (piece === piece.toUpperCase() ? 'белые, ' : 'чёрные, ') + names[piece.toLowerCase()] : ': пусто'));
            control.setAttribute('aria-pressed', String(selected === square));
            if (selected === square) control.classList.add('selected');
            if (targets.has(square)) control.classList.add('target');
            if (highlight.includes(square)) control.classList.add('last-move');
            if (piece) {
                const icon = document.createElement('span');
                icon.className = 'training-piece' + (piece === piece.toUpperCase() ? ' white' : '');
                icon.textContent = glyphs[piece.toLowerCase()] + '\uFE0E';
                icon.setAttribute('aria-hidden', 'true');
                control.append(icon);
                control.draggable = !checking && !attempt && !chosen;
                control.addEventListener('dragstart', event => event.dataTransfer.setData('text/plain', square));
            }
            if (rank === ranks[7] || file === files[0]) {
                const coordinate = document.createElement('span');
                coordinate.className = 'training-coordinate';
                coordinate.textContent = rank === ranks[7] ? file : String(rank);
                control.append(coordinate);
            }
            control.addEventListener('click', () => clickSquare(square));
            control.addEventListener('dragover', event => event.preventDefault());
            control.addEventListener('drop', event => {
                event.preventDefault();
                const from = event.dataTransfer.getData('text/plain');
                if (/^[a-h][1-8]$/.test(from) && !checking && !attempt && !chosen) choose(from, square);
            });
            control.addEventListener('keydown', event => {
                const delta = { ArrowLeft: -1, ArrowRight: 1, ArrowUp: -8, ArrowDown: 8 }[event.key];
                if (delta === undefined) return;
                event.preventDefault();
                const buttons = [...board.querySelectorAll('button')];
                buttons[(buttons.indexOf(control) + delta + 64) % 64].focus();
            });
            board.append(control);
        }
    }

    function clickSquare(square) {
        if (!exercise || checking || attempt || chosen) return;
        if (selected && exercise.legalMoves.some(move => move.startsWith(selected + square))) { choose(selected, square); return; }
        const piece = pieces(exercise.fen).get(square);
        const white = piece && piece === piece.toUpperCase();
        selected = piece && white === (exercise.playerColor === 'WHITE') ? square : null;
        renderBoard();
        board.querySelector(`[data-square="${square}"]`)?.focus();
    }

    function choose(from, to) {
        const options = exercise.legalMoves.filter(move => move.startsWith(from + to));
        if (!options.length) { el('training-status').textContent = 'Такой ход здесь невозможен. Выберите другое поле.'; return; }
        const promotion = el('training-promotion');
        promotion.replaceChildren();
        promotion.hidden = options.length === 1;
        if (options.length === 1) setMove(options[0]);
        else {
            for (const move of options) {
                const button = document.createElement('button');
                button.type = 'button'; button.className = 'btn btn-outline-primary me-1';
                button.textContent = names[move[4]];
                button.addEventListener('click', () => setMove(move)); promotion.append(button);
            }
            el('training-selection').textContent = 'Выберите фигуру для превращения.';
        }
    }

    function setMove(move) {
        chosen = move; selected = null; requestId = null;
        displayFen = exercise.previews[move].fen;
        highlight = [move.slice(0, 2), move.slice(2, 4)];
        el('training-selection').textContent = 'Ваш ход: ' + exercise.previews[move].san + '. Нажмите «Проверить ход».';
        el('training-promotion').hidden = true;
        el('training-submit').disabled = false;
        renderBoard();
    }

    function resetMove() {
        if (checking || !exercise) return;
        generation++; clearTimeout(attemptTimer); clearTimeout(coachTimer);
        selected = chosen = attempt = requestId = explanation = null;
        displayFen = exercise.fen; highlight = [];
        el('training-feedback').hidden = true;
        el('training-promotion').hidden = true;
        el('training-coach-text').hidden = true;
        el('training-coach-retry').hidden = true;
        el('training-submit').disabled = true;
        el('training-reset').disabled = false;
        el('training-selection').textContent = 'Выберите фигуру и поле назначения. Лучший ход скрыт до попытки.';
        el('training-status').textContent = (exercise.playerColor === 'WHITE' ? 'Ход белых.' : 'Ход чёрных.') + ' Найдите хорошее продолжение.';
        renderProgress();
        el('training-last').hidden = !exercise.latestAttemptId;
        renderBoard();
    }

    function renderProgress() {
        el('training-progress').textContent = `Позиция ${exercise.positionNumber} из ${exercise.totalPositions}. Проверенных попыток: ${exercise.attempts}. ${exercise.solved ? 'Позиция решена — можно повторить.' : ''}`;
        el('training-another').disabled = exercise.totalPositions < 2;
        el('training-another').textContent = exercise.totalPositions < 2 ? 'Других позиций в этой партии нет'
            : exercise.positionNumber === exercise.totalPositions ? 'К первой позиции' : 'Следующая позиция';
    }

    async function open({ analysis, ply = null, savedExercise, nextExercise }) {
        const version = ++generation;
        clearTimeout(attemptTimer); clearTimeout(coachTimer);
        checking = false;
        exercise = attempt = chosen = selected = requestId = explanation = null;
        board.replaceChildren();
        el('training-submit').disabled = true;
        el('training-reset').disabled = true;
        el('training-another').disabled = true;
        el('training-progress').textContent = '';
        el('training-last').hidden = true;
        el('training-promotion').hidden = true;
        el('training-coach-text').hidden = true;
        if (!dialog.open) dialog.showModal();
        el('training-status').textContent = 'Загружаю позицию…';
        el('training-feedback').hidden = true;
        try {
            const loaded = nextExercise ? await api('/exercises/' + nextExercise + '/next', 'POST')
                : savedExercise ? await api('/exercises/' + savedExercise) : await api('/exercises', 'POST', { analysisJobId: analysis, ply });
            if (version !== generation) return;
            exercise = loaded;
            localStorage.setItem('training-exercise', exercise.id);
            localStorage.setItem('training-analysis', exercise.analysisJobId);
            el('training-resume').hidden = false;
            el('training-title').textContent = `Найдите хороший ход — партия ${exercise.gameId}, ход ${Math.ceil(exercise.ply / 2)}${exercise.playerColor === 'BLACK' ? '…' : '.'}`;
            resetMove();
        } catch (error) { if (version === generation) el('training-status').textContent = error.message; }
    }

    function formatScore(value) { return value.type === 'MATE' ? (value.value > 0 ? 'мат в ' : 'мат вам в ') + Math.abs(value.value) : (value.value / 100).toFixed(2); }

    function showLine(steps, name) {
        line = steps; lineIndex = 0; lineName = name; renderLine();
    }
    function renderLine() {
        displayFen = lineIndex ? line[lineIndex - 1].fen : exercise.fen;
        const move = lineIndex ? line[lineIndex - 1].uci : null;
        highlight = move ? [move.slice(0, 2), move.slice(2, 4)] : [];
        el('training-line-label').textContent = `${lineName}: ${line.slice(0, lineIndex).map(step => step.san).join(' ') || 'исходная позиция'}`;
        el('training-line-prev').disabled = lineIndex === 0;
        el('training-line-next').disabled = lineIndex === line.length;
        renderBoard();
    }

    async function showAttempt(value, version) {
        if (version !== generation) return;
        attempt = value;
        if (value.status === 'CHECKING') {
            checking = true;
            el('training-status').textContent = 'Stockfish проверяет ход…';
            attemptTimer = setTimeout(async () => {
                try { await showAttempt(await api('/attempts/' + value.id), version); }
                catch (error) { if (version === generation) { checking = false; el('training-status').textContent = error.message; } }
            }, 1000);
            return;
        }
        checking = false; el('training-reset').disabled = false;
        if (value.status === 'FAILED') {
            attempt = null; requestId = null;
            el('training-status').textContent = value.error || 'Проверка прервалась. Повторите попытку.';
            el('training-submit').disabled = !chosen; return;
        }
        const result = value.result;
        exercise.latestAttemptId = value.id;
        const updated = await api('/exercises/' + exercise.id);
        if (version !== generation) return;
        exercise = updated;
        renderProgress();
        el('training-feedback').hidden = false;
        el('training-submit').disabled = true;
        el('training-verdict').textContent = { ACCEPTED: 'Хороший ход — засчитано!', TRY_AGAIN: 'Есть продолжение сильнее.', UNCERTAIN: 'Нужен более глубокий анализ.' }[result.verdict];
        el('training-status').textContent = 'Проверка хода завершена.';
        el('training-evaluation').textContent = `Ваш ход: ${result.chosenSan}. Оценка: ${formatScore(result.chosen.score)}; лучшее продолжение: ${formatScore(result.best.score)}.`;
        showLine(result.chosenLine, 'Ваш вариант');
        await loadExplanation(version);
    }

    async function submit() {
        if (!chosen || checking || attempt) return;
        const version = generation;
        checking = true; requestId ||= crypto.randomUUID();
        el('training-submit').disabled = true; el('training-reset').disabled = true;
        el('training-status').textContent = 'Stockfish проверяет ход…';
        try { await showAttempt(await api('/exercises/' + exercise.id + '/attempts', 'POST', { requestId, move: chosen }), version); }
        catch (error) {
            if (version !== generation) return;
            checking = false;
            if (error.status) requestId = null;
            el('training-status').textContent = error.message;
            el('training-submit').disabled = false; el('training-reset').disabled = false;
        }
    }

    async function loadExplanation(version, retry = false) {
        el('training-coach-status').textContent = 'Codex готовит объяснение…';
        el('training-coach-retry').hidden = true;
        try {
            const loaded = retry && explanation ? await api('/explanations/' + explanation.id + '/retry', 'POST')
                : await api('/attempts/' + attempt.id + '/explanation', 'POST');
            await showExplanation(loaded, version);
        } catch (error) { if (version === generation) { el('training-coach-status').textContent = error.message; el('training-coach-retry').hidden = false; } }
    }

    async function showExplanation(value, version) {
        if (version !== generation) return;
        explanation = value;
        if (value.status === 'SUCCEEDED') {
            el('training-coach-status').textContent = 'Объяснение Codex сохранено. Повторное открытие использует кэш.';
            el('training-coach-text').hidden = false;
            el('training-coach-title').textContent = value.text.title;
            el('training-coach-explanation').textContent = value.text.explanation;
            el('training-coach-tip').textContent = 'На тренировке: ' + value.text.practiceTip;
        } else if (value.status === 'FAILED') {
            el('training-coach-status').textContent = value.error || 'Не удалось получить объяснение.';
            el('training-coach-retry').hidden = value.launches >= 3;
        } else {
            coachTimer = setTimeout(async () => {
                try { await showExplanation(await api('/explanations/' + value.id), version); }
                catch (error) { if (version === generation) { el('training-coach-status').textContent = error.message; el('training-coach-retry').hidden = false; } }
            }, 1500);
        }
    }

    el('training-submit').addEventListener('click', submit);
    el('training-reset').addEventListener('click', resetMove);
    el('training-retry-move').addEventListener('click', resetMove);
    el('training-close').addEventListener('click', () => dialog.close());
    dialog.addEventListener('close', () => { generation++; clearTimeout(attemptTimer); clearTimeout(coachTimer); checking = false; });
    el('training-best-line').addEventListener('click', () => showLine(attempt.result.bestLine, 'Лучшая линия'));
    el('training-chosen-line').addEventListener('click', () => showLine(attempt.result.chosenLine, 'Ваш вариант'));
    el('training-line-prev').addEventListener('click', () => { if (lineIndex > 0) { lineIndex--; renderLine(); } });
    el('training-line-next').addEventListener('click', () => { if (lineIndex < line.length) { lineIndex++; renderLine(); } });
    el('training-coach-retry').addEventListener('click', () => loadExplanation(generation, true));
    el('training-another').addEventListener('click', () => {
        if (exercise && exercise.totalPositions > 1) open({ nextExercise: exercise.id });
    });
    el('training-last').addEventListener('click', async () => {
        const version = generation;
        try { await showAttempt(await api('/attempts/' + exercise.latestAttemptId), version); }
        catch (error) { if (version === generation) el('training-status').textContent = error.message; }
    });
    el('training-resume').hidden = !localStorage.getItem('training-exercise');
    el('training-resume').addEventListener('click', () => open({ savedExercise: localStorage.getItem('training-exercise') }));
    window.ChessTrainer = { start: (analysis, ply = null) => open({ analysis, ply }) };
})();
