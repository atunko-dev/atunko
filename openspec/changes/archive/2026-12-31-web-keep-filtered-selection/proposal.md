## Why

Typing in the search field or changing the tag filter or sort order cleared the selected recipes.

## What Changes

- The selection is kept, hidden recipes included, and the action bar says how many are not shown (WEB_0001.21).
- Unchecking a recipe also unselects a hidden composite that contains it, which would otherwise still run it.

## Capabilities

### Modified Capabilities

- `web-enhancements`: selection survives filtering

## Impact

`atunko-web` only.
