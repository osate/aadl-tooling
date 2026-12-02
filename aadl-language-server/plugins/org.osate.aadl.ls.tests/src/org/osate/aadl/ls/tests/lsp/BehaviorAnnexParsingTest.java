/*******************************************************************************
 * Copyright (c) 2004-2026 Carnegie Mellon University and others. (see Contributors file).
 * All Rights Reserved.
 *
 * NO WARRANTY. ALL MATERIAL IS FURNISHED ON AN "AS-IS" BASIS. CARNEGIE MELLON UNIVERSITY MAKES NO WARRANTIES OF ANY
 * KIND, EITHER EXPRESSED OR IMPLIED, AS TO ANY MATTER INCLUDING, BUT NOT LIMITED TO, WARRANTY OF FITNESS FOR PURPOSE
 * OR MERCHANTABILITY, EXCLUSIVITY, OR RESULTS OBTAINED FROM USE OF THE MATERIAL. CARNEGIE MELLON UNIVERSITY DOES NOT
 * MAKE ANY WARRANTY OF ANY KIND WITH RESPECT TO FREEDOM FROM PATENT, TRADEMARK, OR COPYRIGHT INFRINGEMENT.
 *
 * This program and the accompanying materials are made available under the terms of the Eclipse Public License 2.0
 * which is available at https://www.eclipse.org/legal/epl-2.0/
 * SPDX-License-Identifier: EPL-2.0
 *
 * Created, in part, with funding and support from the United States Government. (see Acknowledgments file).
 *
 * This program includes and/or can make use of certain third party source code, object code, documentation and other
 * files ("Third Party Software"). The Third Party Software that is used by this program is dependent upon your system
 * configuration. By using this program, You agree to comply with any and all relevant Third Party Software terms and
 * conditions contained in any such Third Party Software or separate license file distributed with such Third Party
 * Software. The parties who own the Third Party Software ("Third Party Licensors") are intended third party beneficiaries
 * to this license with respect to the terms applicable to their Third Party Software. Third Party Software licenses
 * only apply to the Third Party Software and not any other portion of this program or this program as a whole.
 *******************************************************************************/
package org.osate.aadl.ls.tests.lsp;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.eclipse.emf.common.util.URI;
import org.eclipse.lsp4j.Diagnostic;
import org.eclipse.lsp4j.DiagnosticSeverity;
import org.eclipse.lsp4j.Position;
import org.eclipse.lsp4j.Range;
import org.eclipse.xtext.ide.server.contentassist.ContentAssistService;
import org.junit.Test;
import org.osate.aadl.ls.AadlLanguageServer;
import org.osate.aadl.ls.services.EmbeddedBehaviorAnnexContentAssistService;

/**
 * Exercises parsing and scoped completion in Behavior Annex subclauses embedded in AADL documents.
 */
public class BehaviorAnnexParsingTest extends AbstractAadlLanguageServerTest {

	@Test
	public void referenceCompletionIncludesBehaviorAndClassifierMembers() throws Exception {
		var provider = resourceServerProviderRegistry
				.getResourceServiceProvider(URI.createFileURI("/behavior-annex-completion.aadl"));
		assertTrue(provider.get(ContentAssistService.class) instanceof EmbeddedBehaviorAnnexContentAssistService);
		assertReferenceCompletion("in|put", "input", "input", "package");
	}

	@Test
	public void qualifiedReferenceCompletionReplacesOnlyTheQualifiedName() throws Exception {
		assertReferenceCompletion("Behavior_Annex_Completion::Pa|ylo[1]", "behavior_annex_completion::Payload",
				"Behavior_Annex_Completion::Paylo", "input");
	}

	@Test
	public void referenceCompletionUsesMembersOfTheReceiver() throws Exception {
		assertReferenceCompletion("self.in|pu", "input", "inpu", "counter");
	}

	@Test
	public void referenceCompletionAfterDotUsesMembersOfTheReceiver() throws Exception {
		assertReferenceCompletion("self.|", "input", "", "counter");
	}

	@Test
	public void referenceCompletionAtAnEmptyAssignmentValue() throws Exception {
		assertReferenceCompletion("|", "input", "", "package");
	}

	@Test
	public void unindexedReferenceCompletionUsesMembersOfTheReceiver() throws Exception {
		assertReferenceCompletion("#Timing_Properties::Period[self.in|pu]", "input", "inpu", "counter");
	}

	@Test
	public void qualifiedReferenceCompletionAfterNamespaceSeparator() throws Exception {
		assertReferenceCompletion("completion_types::|", "completion_types::Message", "completion_types::", "input");
	}

	private void assertReferenceCompletion(String expression, String expected, String replacedText, String excluded)
			throws Exception {
		var fixture = Files.readString(Path.of("test-models", "lsp-completion", "behavior-annex-completion.aadl"));
		var markedSource = fixture.replace("counter := input", "counter := " + expression);
		var cursorOffset = markedSource.indexOf('|');
		var source = markedSource.substring(0, cursorOffset) + markedSource.substring(cursorOffset + 1);
		var lineStart = source.lastIndexOf('\n', cursorOffset - 1) + 1;
		var line = (int) source.substring(0, lineStart).chars().filter(character -> character == '\n').count();
		testCompletion(configuration -> {
			configuration.setFilePath("behavior-annex-completion.aadl");
			configuration.setFilesInScope(Map.of("completion-types.aadl", """
					package completion_types
					public
						data Message
						end Message;
					end completion_types;
					"""));
			configuration.setModel(source);
			configuration.setLine(line);
			configuration.setColumn(cursorOffset - lineStart);
			configuration.setAssertCompletionList(completions -> {
				var labels = completions.getItems().stream().map(item -> item.getLabel()).toList();
				var proposal = completions.getItems()
						.stream()
						.filter(item -> expected.equalsIgnoreCase(item.getLabel()))
						.findFirst()
						.orElse(null);
				assertNotNull(labels.toString(), proposal);
				assertFalse(labels.toString(), labels.contains(excluded));
				var edit = proposal.getTextEdit().getLeft();
				assertTrue(edit.getNewText(), expected.equalsIgnoreCase(edit.getNewText()));
				var start = replacedText.isEmpty() ? cursorOffset
						: source.indexOf(replacedText, source.indexOf("counter :="));
				org.junit.Assert.assertEquals(new Range(new Position(line, start - lineStart),
						new Position(line, start - lineStart + replacedText.length())), edit.getRange());
			});
		});
	}

	@Test
	public void reservedTransitionNameAfterValidTransitionProducesDiagnostic() {
		org.junit.Assert.assertTrue(languageServer instanceof AadlLanguageServer);
		initialize();
		String source = """
				package behavior_annex_test
				public

					thread t
					end t;

					thread implementation t.i
						annex behavior_specification {**
							states
								idle: initial complete state;
								transmitting: complete state;
							transitions
								start [2]: idle -[]-> transmitting;
								complete [3]: transmitting -[]-> idle;
						**};
					end t.i;

				end behavior_annex_test;
				""";
		String uri = writeFile("behavior-annex.aadl", source);
		open(uri, source);

		Map<String, List<Diagnostic>> diagnostics = getDiagnostics();
		List<Diagnostic> forFile = diagnostics.getOrDefault(uri, List.of());
		Diagnostic reservedNameError = forFile.stream()
				.filter(d -> d.getSeverity() == DiagnosticSeverity.Error && d.getMessage().contains("'complete'"))
				.findFirst()
				.orElse(null);
		assertNotNull("Expected reserved transition name diagnostic, got: " + forFile, reservedNameError);

		List<String> lines = source.lines().toList();
		int line = 0;
		while (!lines.get(line).contains("complete [3]")) {
			line++;
		}
		int character = lines.get(line).indexOf("complete");
		org.junit.Assert.assertEquals(
				new Range(new Position(line, character), new Position(line, character + "complete".length())),
				reservedNameError.getRange());
	}
}
