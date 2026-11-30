# Specification Quality Checklist: ターミナルのブラウザ連携

**Purpose**: Validate specification completeness and quality before proceeding to planning
**Created**: 2026-11-30
**Feature**: [spec.md](../spec.md)

## Content Quality

- [x] No implementation details (languages, frameworks, APIs)
- [x] Focused on user value and business needs
- [x] Written for non-technical stakeholders
- [x] All mandatory sections completed

## Requirement Completeness

- [x] No [NEEDS CLARIFICATION] markers remain
- [x] Requirements are testable and unambiguous
- [x] Success criteria are measurable
- [x] Success criteria are technology-agnostic (no implementation details)
- [x] All acceptance scenarios are defined
- [x] Edge cases are identified
- [x] Scope is clearly bounded
- [x] Dependencies and assumptions identified

## Feature Readiness

- [x] All functional requirements have clear acceptance criteria
- [x] User scenarios cover primary flows
- [x] Feature meets measurable objectives defined in Success Criteria
- [x] No implementation details leak into specification

## Notes

- OSC 8・`BROWSER`・`terminal.open` は、既存の仕組みとの境目を示すために名前を出している（手段の指定ではなく、触らない・使う物の範囲を決めるため）
- 原則 VII（持ち歩きの道具）: 外出先でトークンが切れた時の逃げ道として必要。Gateway 側にブラウザを動かす方式やアプリ内ブラウザは範囲外に書いた
- 原則 IV（秘密）: 戻りの中身を出さない（FR-015）、待ち受けは端末の中だけ（FR-010）
