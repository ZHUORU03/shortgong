const { money } = require('./fmt')

/** Skill posts are stored as wanted listings under existing category names. */
function isSkillCategory(category) {
  const name = typeof category === 'string' ? category : category && category.name
  return /技能|互助|PPT|排版|剪辑|摄影|修图|设计/i.test(name || '')
}

function formatWantedBudget(wanted) {
  if (wanted.budgetMax === null || wanted.budgetMax === undefined || wanted.budgetMax === '') return ''
  const max = `¥${money(wanted.budgetMax)}`
  if (wanted.budgetMin === null || wanted.budgetMin === undefined || wanted.budgetMin === '') return `预算 ${max} 内`
  const min = `¥${money(wanted.budgetMin)}`
  return min === max ? `预算 ${max}` : `预算 ${min}–${max}`
}

module.exports = { isSkillCategory, formatWantedBudget }
