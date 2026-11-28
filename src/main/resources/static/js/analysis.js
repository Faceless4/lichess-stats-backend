(() => {
    'use strict';

    if (document.getElementById('application-controls')?.dataset.serverRendered !== 'true') return;

    const element = id => document.getElementById(id);
    const message = element('analysis-message');
    const active = job => job.status === 'PENDING' || job.status === 'RUNNING';
    let gamesPage = 0;
    let games = [];
    let jobs = [];
    let selectedJob = null;
    let movesPage = 0;
    let timer;
    let refreshVersion = 0;
    let movesVersion = 0;

    async function request(path, method = 'GET') {
        const token = localStorage.getItem('token');
        if (!token) throw new Error('Sign in, link your Lichess profile and synchronize games to start analysis.');
        const response = await fetch(path, { method, headers: { Authorization: 'Bearer ' + token } });
        const data = await response.json().catch(() => ({}));
        if (response.status === 401) {
            localStorage.removeItem('token');
            throw new Error('Your session expired. Please sign in again.');
        }
        if (!response.ok) {
            throw new Error(data.message || 'The analysis request failed.');
        }
        return data;
    }

    function button(label, action) {
        const control = document.createElement('button');
        control.type = 'button';
        control.className = 'btn btn-sm btn-outline-primary me-2';
        control.textContent = label;
        control.addEventListener('click', async () => {
            control.disabled = true;
            try { await action(); } catch (error) { message.textContent = error.message; }
            finally { control.disabled = false; }
        });
        return control;
    }

    function cell(row, value) {
        const column = document.createElement('td');
        column.textContent = value;
        row.append(column);
        return column;
    }

    function progress(job) {
        return `${job.status}: ${job.processedMoves}/${job.totalMoves} moves, ${job.weakMoves} weak moves`;
    }

    async function select(job) {
        selectedJob = job;
        movesPage = 0;
        await loadMoves();
    }

    function renderGames() {
        const body = element('analysis-games');
        body.replaceChildren();
        for (const game of games) {
            const row = document.createElement('tr');
            cell(row, game.lichessGameId);
            cell(row, game.opponentUsername);
            cell(row, game.playerColor || 'Unknown');
            const job = jobs.find(candidate => candidate.gameId === game.id && candidate.sourceId === game.sourceId);
            cell(row, job ? progress(job) : game.sourceAvailable ? 'Not analyzed' : 'Synchronize again to obtain moves');
            const actions = cell(row, '');
            const analyze = button('Analyze', async () => {
                const submitted = await request(`/api/me/games/${game.id}/analysis`, 'POST');
                message.textContent = submitted.status === 'SUCCEEDED' ? 'Showing saved analysis.' : 'Analysis queued. You can leave this page and return later.';
                await select(submitted);
                await refresh();
            });
            analyze.disabled = !game.sourceAvailable || !game.playerColor;
            actions.append(analyze);
            if (job) actions.append(button('View moves', () => select(job)));
            if (job?.status === 'SUCCEEDED' && job.weakMoves > 0) {
                actions.append(button('Потренироваться', () => window.ChessTrainer.start(job.id)));
            }
            body.append(row);
        }
    }

    function renderJobs() {
        const list = element('analysis-jobs');
        list.replaceChildren();
        for (const job of jobs) {
            const item = document.createElement('li');
            item.append(document.createTextNode(`Game ${job.gameId} (${job.playerColor}) — ${progress(job)}. `));
            if (job.lastError) item.append(document.createTextNode(job.lastError + ' '));
            item.append(button('View moves', () => select(job)));
            if (active(job)) {
                item.append(button('Cancel', async () => {
                    await request('/api/me/analysis-jobs/' + job.id, 'DELETE');
                    await refresh();
                }));
            }
            list.append(item);
        }
    }

    function score(value) {
        if (value.type === 'MATE') return value.value > 0 ? `Mate in ${value.value}` : `Mated in ${Math.abs(value.value)}`;
        return (value.value / 100).toFixed(2);
    }

    async function loadMoves() {
        if (!selectedJob) return;
        const version = ++movesVersion;
        const weakOnly = element('analysis-weak-only').checked;
        const result = await request(`/api/me/analysis-jobs/${selectedJob.id}/moves?weakOnly=${weakOnly}&page=${movesPage}&size=25`);
        if (version !== movesVersion) return;
        element('analysis-results').hidden = false;
        element('analysis-result-title').textContent = `Game ${selectedJob.gameId}: ${progress(selectedJob)}${selectedJob.status === 'SUCCEEDED' ? '' : ' (partial results)'}`;
        element('training-next').disabled = selectedJob.status !== 'SUCCEEDED' || !selectedJob.weakMoves;
        const body = element('analysis-moves');
        body.replaceChildren();
        for (const move of result.content) {
            const row = document.createElement('tr');
            const fields = move.fen.split(' ');
            cell(row, `${fields[5]}${fields[1] === 'w' ? '.' : '...'} (ply ${move.ply})`);
            cell(row, move.playedMove);
            cell(row, move.best.bestMove);
            cell(row, `${score(move.best.score)} / ${score(move.played.score)}`);
            cell(row, move.lossCp === null ? '—' : String(move.lossCp));
            cell(row, move.quality.replaceAll('_', ' '));
            const position = cell(row, '');
            if (!['BEST', 'GOOD', 'UNASSESSED'].includes(move.quality) && selectedJob.status === 'SUCCEEDED') {
                const sourceJob = selectedJob.id;
                position.append(button('Потренироваться', () => window.ChessTrainer.start(sourceJob, move.ply)));
            }
            const details = document.createElement('details');
            const summary = document.createElement('summary');
            summary.textContent = 'FEN and continuation';
            const fen = document.createElement('code');
            fen.textContent = move.fen;
            const variation = document.createElement('p');
            variation.textContent = `Best: ${move.best.pv.join(' ')}. Played: ${move.played.pv.join(' ')}. Depth: ${move.best.depth}/${move.played.depth}.`;
            details.append(summary, fen, variation);
            position.append(details);
            body.append(row);
        }
        element('analysis-move-page').textContent = result.totalElements
            ? `Page ${movesPage + 1}; ${result.totalElements} ${weakOnly ? 'weak' : 'analyzed'} moves.`
            : selectedJob.status === 'SUCCEEDED' ? 'No moves match this filter.' : 'No saved moves match this filter yet.';
        element('analysis-moves-prev').disabled = movesPage === 0;
        element('analysis-moves-next').disabled = (movesPage + 1) * result.size >= result.totalElements;
    }

    async function refresh() {
        clearTimeout(timer);
        const version = ++refreshVersion;
        if (!localStorage.getItem('token')) {
            message.textContent = 'Sign in, link your Lichess profile and synchronize games to start analysis.';
            return;
        }
        try {
            const [page, history] = await Promise.all([
                request(`/api/me/games?page=${gamesPage}&size=10&sort=playedAt,desc`), request('/api/me/analysis-jobs')
            ]);
            if (version !== refreshVersion) return;
            games = page.content;
            jobs = history;
            renderGames();
            renderJobs();
            element('analysis-games-prev').disabled = gamesPage === 0;
            element('analysis-games-next').disabled = page.last;
            if (selectedJob) {
                selectedJob = jobs.find(job => job.id === selectedJob.id) || selectedJob;
                await loadMoves();
            }
            if (!games.length) message.textContent = 'No games in this profile yet. Synchronize from Lichess, then refresh.';
            if (jobs.some(active)) timer = setTimeout(refresh, 2000);
        } catch (error) {
            if (version !== refreshVersion) return;
            message.textContent = error.message;
            if (jobs.some(active) && localStorage.getItem('token')) timer = setTimeout(refresh, 5000);
        }
    }

    element('analysis-refresh').addEventListener('click', refresh);
    element('training-next').addEventListener('click', () => { if (selectedJob) window.ChessTrainer.start(selectedJob.id); });
    element('analysis-games-prev').addEventListener('click', () => { gamesPage--; refresh(); });
    element('analysis-games-next').addEventListener('click', () => { gamesPage++; refresh(); });
    element('analysis-moves-prev').addEventListener('click', () => { movesPage--; loadMoves().catch(error => { message.textContent = error.message; }); });
    element('analysis-moves-next').addEventListener('click', () => { movesPage++; loadMoves().catch(error => { message.textContent = error.message; }); });
    element('analysis-weak-only').addEventListener('change', () => {
        movesPage = 0;
        loadMoves().catch(error => { message.textContent = error.message; });
    });
    refresh();
})();
