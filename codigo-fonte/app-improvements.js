(() => {
  const STORE = 'campoclaro:v1';
  const selectedPlots = new Set();
  let hasChosenPlots = false;
  let filterExpanded = false;
  let scheduled = false;
  let enhancing = false;
  let historyRenderApplied = false;
  let observer;

  const escapeHtml = value => String(value ?? '').replace(/[&<>'"]/g, char => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', "'": '&#39;', '"': '&quot;' })[char]);
  const format = value => new Intl.NumberFormat('pt-BR', { maximumFractionDigits: 2 }).format(Number(value || 0));
  const data = () => {
    try { return JSON.parse(localStorage.getItem(STORE) || '{}'); } catch (_) { return {}; }
  };
  const saveData = value => localStorage.setItem(STORE, JSON.stringify(value));
  const today = () => window.todayISO();
  const rangeFor = state => {
    if (state.selectedPeriod === 'all') return null;
    const [year, month] = String(state.selectedPeriod || today().slice(0, 7)).split('-').map(Number);
    return { start: `${year}-${String(month).padStart(2, '0')}-01`, end: `${year}-${String(month).padStart(2, '0')}-${String(new Date(year, month, 0).getDate()).padStart(2, '0')}` };
  };
  const isInRange = (date, range) => !range || (String(date) >= range.start && String(date) <= range.end);
  const lines = log => Array.isArray(log?.inputs)
    ? log.inputs.filter(line => line?.inputId && Number(line.quantity) > 0)
    : log?.inputId && Number(log.quantity) > 0 ? [log] : [];

  const replaceTerminology = root => {
    const walker = document.createTreeWalker(root, NodeFilter.SHOW_TEXT, {
      acceptNode(node) {
        const tag = node.parentElement?.tagName;
        return ['SCRIPT', 'STYLE', 'TEXTAREA', 'OPTION'].includes(tag) ? NodeFilter.FILTER_REJECT : NodeFilter.FILTER_ACCEPT;
      }
    });
    const nodes = [];
    while (walker.nextNode()) nodes.push(walker.currentNode);
    nodes.forEach(node => {
      const next = node.nodeValue
        .replace(/\bUPS\b/g, 'Talhões')
        .replace(/\bUPs\b/g, 'Talhões')
        .replace(/\bups\b/g, 'talhões')
        .replace(/\bUP\b/g, 'Talhão')
        .replace(/\bup\b/g, 'talhão');
      if (next !== node.nodeValue) node.nodeValue = next;
    });
  };

  const labelTables = root => {
    root.querySelectorAll('table').forEach(table => {
      const headers = [...table.querySelectorAll('thead th')].map(header => header.textContent.trim());
      table.querySelectorAll('tbody tr').forEach(row => {
        [...row.children].forEach((cell, index) => cell.dataset.label = headers[index] || 'Informação');
      });
    });
  };

  const farmFilter = document.querySelector('#plotFarmFilter');
  const plotOptions = document.querySelector('#filteredPlotOptions');
  const updatePlotOptions = () => {
    const state = data();
    const farm = farmFilter.value;
    plotOptions.innerHTML = (state.plots || []).filter(plot => !farm || plot.farm === farm).map(plot => `<label><input type="checkbox" name="filteredPlot" value="${escapeHtml(plot.id)}"><span>${escapeHtml(plot.name)}<small>${format(plot.area)} ha</small></span></label>`).join('');
  };
  document.querySelector('#openPlotFilter').onclick = () => {
    const selected = farmFilter.value;
    const farms = [...new Set((data().plots || []).map(plot => plot.farm || ''))].sort();
    farmFilter.innerHTML = '<option value="">Todas as fazendas</option>' + farms.filter(Boolean).map(farm => `<option value="${escapeHtml(farm)}">${escapeHtml(farm)}</option>`).join('');
    farmFilter.value = selected;
    if (!plotOptions.children.length) updatePlotOptions();
    document.querySelector('#plotFilterDialog').showModal();
  };
  farmFilter.onchange = updatePlotOptions;
  document.querySelector('#applyPlotFilter').onclick = () => {
    document.querySelector('#plotsGrid').innerHTML = window.renderPlots();
    document.querySelector('#plotFilterDialog').close();
  };
  document.querySelector('#resetPlotFilter').onclick = () => {
    farmFilter.value = '';
    updatePlotOptions();
    document.querySelector('#plotsGrid').innerHTML = window.renderPlots();
    document.querySelector('#plotFilterDialog').close();
  };

  const renderStockTotals = () => {
    const chart = document.querySelector('#stockMovementChart');
    if (!chart) return;
    const state = data();
    const movements = window.stockPeriodMovements();
    let summary = chart.querySelector('.stock-flow-totals');
    if (!summary) {
      summary = document.createElement('div');
      summary.className = 'stock-flow-totals';
      chart.prepend(summary);
    }
    const groups = new Map();
    movements.forEach(movement => {
      const input = (state.inputs || []).find(item => item.id === movement.inputId);
      const key = (input?.name || 'Insumo removido') + '|' + (movement.unit || input?.unit || '');
      const group = groups.get(key) || { entrada: 0, baixa: 0 };
      if (movement.type === 'entrada' || movement.type === 'baixa') group[movement.type] += Number(movement.quantity || 0);
      groups.set(key, group);
    });
    summary.innerHTML = [...groups.entries()].map(([key, group]) => {
      const [name, unit] = key.split('|');
      return `<div class="stock-flow-pair"><span class="stock-flow-name">${escapeHtml(name)}</span><div><small>Entradas</small><b>${format(group.entrada)} ${escapeHtml(unit)}</b></div><div><small>Saídas</small><b>${format(group.baixa)} ${escapeHtml(unit)}</b></div></div>`;
    }).join('');
  };

  const renderConsumption = () => {
    const section = document.querySelector('.input-usage-summary');
    if (!section) return;
    const state = data();
    const range = rangeFor(state);
    const plots = state.plots || [];
    const inputs = state.inputs || [];
    const activities = state.activities || [];
    const usedPlotIds = new Set();
    activities.forEach(task => (task.logs || []).forEach(log => {
      if (isInRange(log.date, range) && lines(log).length) usedPlotIds.add(task.plotId);
    }));
    const availablePlots = plots.filter(plot => usedPlotIds.has(plot.id));
    if (!hasChosenPlots) availablePlots.forEach(plot => selectedPlots.add(plot.id));
    [...selectedPlots].forEach(id => { if (!usedPlotIds.has(id)) selectedPlots.delete(id); });
    const totals = new Map();
    const details = new Map();
    activities.forEach(task => {
      if (!selectedPlots.has(task.plotId)) return;
      (task.logs || []).filter(log => isInRange(log.date, range)).forEach(log => lines(log).forEach(line => {
        const input = inputs.find(item => item.id === line.inputId);
        const key = `${input?.name || 'Insumo removido'}|${line.unit || input?.unit || ''}`;
        totals.set(key, (totals.get(key) || 0) + Number(line.quantity || 0));
        const plotName = plots.find(plot => plot.id === task.plotId)?.name || 'Talhão removido';
        const detailKey = plotName + '|' + key;
        details.set(detailKey, (details.get(detailKey) || 0) + Number(line.quantity || 0));
      }));
    });
    const filters = availablePlots.length
      ? `<div class="consumption-filter"><button type="button" class="btn btn-outline consumption-filter-toggle" data-toggle-consumption-filter aria-expanded="${filterExpanded}" aria-controls="consumptionFilterOptions">Filtro</button><div id="consumptionFilterOptions" class="consumption-filter-options" ${filterExpanded ? '' : 'hidden'}>${availablePlots.map(plot => `<label><input type="checkbox" data-consumption-plot="${escapeHtml(plot.id)}" ${selectedPlots.has(plot.id) ? 'checked' : ''}><span>${escapeHtml(plot.name)}</span></label>`).join('')}</div></div>`
      : '';
    const rows = [...totals.entries()].map(([key, quantity]) => {
      const [name, unit] = key.split('|');
      return `<div class="consumption-total-row"><span>${escapeHtml(name)}</span><b>${format(quantity)} ${escapeHtml(unit)}</b></div>`;
    }).join('');
    const detailRows = [...details.entries()].map(([key, quantity]) => {
      const [plot, name, unit] = key.split('|');
      return `<div class="consumption-total-row"><span><b>${escapeHtml(plot)}</b><br>${escapeHtml(name)}</span><b>${format(quantity)} ${escapeHtml(unit)}</b></div>`;
    }).join('');
    section.innerHTML = `<div class="panel-heading"><div><h2>Consumo por talhão</h2><p>Selecione os talhões.</p></div></div>${filters}<div class="consumption-details">${detailRows}</div><div class="consumption-total"><b>Total dos talhões filtrados</b>${rows || '<small>Sem consumo nos talhões.</small>'}</div>`;
  };

  const archivePlan = (id, mode) => {
    const state = data();
    const plan = (state.plans || []).find(item => item.id === id);
    if (!plan) return;
    const completing = mode === 'complete';
    const message = completing
      ? 'Concluir este planejamento?'
      : 'Excluir este planejamento e desfazer as baixas?';
    if (!confirm(message)) return;
    if (!completing) {
      const tasks = (state.activities || []).filter(task => task.planId === id);
      const taskIds = new Set(tasks.map(task => task.id));
      const logIds = new Set(tasks.flatMap(task => (task.logs || []).map(log => log.id)));
      state.activities = (state.activities || []).filter(task => !taskIds.has(task.id));
      state.movements = (state.movements || []).filter(movement => !taskIds.has(movement.taskId) && !logIds.has(movement.logId));
      state.plans = (state.plans || []).filter(plan => plan.id !== id);
      (state.inputs || []).forEach(input => input.quantity = (state.movements || []).filter(m => m.inputId === input.id).reduce((sum,m) => sum + (m.type === 'entrada' ? 1 : -1) * Number(m.quantity || 0), 0));
      window.commitPlanState(state, 'Planejamento removido; estoque atualizado.');
      return;
    }
    const keptPlots = [];
    (state.activities || []).forEach(task => {
      if (task.planId !== id) return;
      const done = (task.logs || []).reduce((sum, log) => sum + Number(log.doneUP || 0), 0);
      const target = Number(task.plannedUP || 0);
      const keep = done > 0.005;
      if (keep) {
        task.historyCompleted = true;
        task.historyAt = (task.logs || []).map(log => log.date).filter(Boolean).sort().pop() || today();
        task.cancelled = false;
        keptPlots.push(task.plotId);
        if (!completing) task.planId = '';
      } else {
        task.cancelled = true;
      }
    });
    if (completing) {
      plan.plotIds = keptPlots;
      plan.completedAt = today();
    } else {
      state.plans = (state.plans || []).filter(item => item.id !== id);
    }
    window.commitPlanState(state, 'Planejamento concluído. Registros iniciados preservados no histórico.');
  };

  const configureHistoryRules = () => {
    const originalStatus = window.taskStatus;
    if (originalStatus && !window.__agroHistoryStatus) {
      window.__agroHistoryStatus = originalStatus;
      window.taskStatus = task => task?.historyCompleted ? 'Concluído' : originalStatus(task);
      historyRenderApplied = true;
    }
    if (!window.__agroRemaining) {
      const originalRemaining = window.remainingUP;
      window.__agroRemaining = originalRemaining;
      window.remainingUP = task => task?.historyCompleted ? 0 : originalRemaining(task);
    }
    const originalTaskInPeriod = window.taskInPeriod;
    if (originalTaskInPeriod && !window.__agroHistoryPeriod) {
      window.__agroHistoryPeriod = originalTaskInPeriod;
      window.taskInPeriod = task => {
        const range = rangeFor(data());
        if (task?.historyCompleted && isInRange(task.historyAt || task.updatedAt, range)) return true;
        return originalTaskInPeriod(task);
      };
      historyRenderApplied = true;
    }

    window.completePlan = id => archivePlan(id, 'complete');
    window.removePlan = id => archivePlan(id, 'remove');
  };

  const preventCancelledDrafts = () => {
    const form = document.querySelector('#activityForm');
    const dialog = document.querySelector('#activityDialog');
    const duplicate = document.querySelector('#completedDuplicateDialog');
    if (!form || !dialog || dialog.dataset.cancelCleanup) return;
    dialog.dataset.cancelCleanup = 'true';
    dialog.addEventListener('close', () => {
      ['taskId', 'logId', 'confirmed', 'allowDuplicate', 'duplicateTask', 'duplicateLog'].forEach(key => delete form.dataset[key]);
      if (duplicate?.open) duplicate.close();
    });
  };

  document.addEventListener('change', event => {
    const box = event.target.closest('[data-consumption-plot]');
    if (!box) return;
    hasChosenPlots = true;
    if (box.checked) selectedPlots.add(box.dataset.consumptionPlot);
    else selectedPlots.delete(box.dataset.consumptionPlot);
    renderConsumption();
  });

  document.addEventListener('click', event => {
    if (event.target.closest('[data-toggle-consumption-filter]')) {
      filterExpanded = !filterExpanded;
      renderConsumption();
      return;
    }
    const cancel = event.target.closest('.close-modal,.cancel-modal');
    if (cancel) {
      event.preventDefault();
      event.stopImmediatePropagation();
      cancel.closest('dialog')?.close();
      return;
    }
    const complete = event.target.closest('[data-complete-plan]');
    if (complete) {
      event.preventDefault();
      event.stopImmediatePropagation();
      archivePlan(complete.dataset.completePlan, 'complete');
      return;
    }
    const remove = event.target.closest('[data-delete-plan]');
    if (remove) {
      event.preventDefault();
      event.stopImmediatePropagation();
      archivePlan(remove.dataset.deletePlan, 'remove');
      return;
    }
    const planned = event.target.closest('.plan-card-title');
    if (!planned) return;
    const plan = planned.closest('.plan-card')?.querySelector('[data-edit-plan]');
    if (!plan) return;
    event.preventDefault();
    event.stopImmediatePropagation();
    window.openPlan?.(plan.dataset.editPlan);
  }, true);

  const enhance = () => {
    scheduled = false;
    enhancing = true;
    observer?.disconnect();
    configureHistoryRules();
    preventCancelledDrafts();

    labelTables(document);
    renderStockTotals();
    renderConsumption();
    if (historyRenderApplied) {
      historyRenderApplied = false;
      window.render?.();
    }
    enhancing = false;
    observer?.observe(document.body, { childList: true, subtree: true });
    window.markAppReady?.();
  };
  const schedule = () => {
    if (scheduled) return;
    scheduled = true;
    requestAnimationFrame(enhance);
  };
  observer = new MutationObserver(schedule);
  observer.observe(document.body, { childList: true, subtree: true });
  schedule();
})();


