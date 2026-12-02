# Fix report: onboarding teacher and group lists

## Error

The API returned HTTP 200 for `getTeachers` and `getGroupnames`, but teacher/group choices could appear empty in onboarding.

## Cause

The UI discarded load/decode failures without displaying them and continued to show a loading placeholder. Gson also reads the API response DTOs reflectively, so release shrinking must preserve those model fields.

## Fix

The release rules retain the API response models. Onboarding now distinguishes loading, empty, and failed states, shows the error, and provides a retry action. The list picker also shows an explicit empty or no-match state.

